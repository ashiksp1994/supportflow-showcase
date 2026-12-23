package com.supportflow.conversation;

import com.supportflow.tenancy.TenantContext;
import com.supportflow.conversation.ConversationEvents.MessagePosted;
import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import com.supportflow.web.CurrentUser;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The thread of a ticket. Same rules as before the split: customers see and write on their own tickets only and
 * never see internal notes; nobody writes on a closed ticket. The ticket facts come from the local copy, so a ticket
 * created a moment ago may answer 404 for a short while (eventual consistency).
 */
@Service
class ConversationService {

    record MessageView(UUID id, UUID authorId, String authorName, boolean fromStaff, String body,
                       boolean internal, Instant createdAt) {
    }

    private final MessageRepository messages;
    private final ConversationTicketRepository tickets;
    private final UserDirectory users;
    private final ApplicationEventPublisher events;

    ConversationService(MessageRepository messages, ConversationTicketRepository tickets, UserDirectory users,
                        ApplicationEventPublisher events) {
        this.messages = messages;
        this.tickets = tickets;
        this.users = users;
        this.events = events;
    }

    record ExportedMessage(UUID ticketId, UUID id, String authorName, boolean fromStaff, String body, boolean internal,
                           Instant createdAt) {
    }

    /** GDPR Art. 15/20: the messages part of "Download my data". */
    @Transactional(readOnly = true)
    List<ExportedMessage> exportFor(CurrentUser caller) {
        List<Message> mine = messages.findAllConcerning(caller.id());
        Map<UUID, Person> authors = users.findAllById(mine.stream().map(Message::authorId).collect(Collectors.toSet()));
        return mine.stream().map(m -> {
            Person author = authors.get(m.authorId());
            return new ExportedMessage(m.ticketId(), m.id(), author == null ? "Unknown" : author.name(),
                    author != null && author.isStaff(), m.body(), m.internal(), m.createdAt());
        }).toList();
    }

    @Transactional(readOnly = true)
    List<MessageView> messages(CurrentUser caller, UUID ticketId) {
        load(caller, ticketId);
        List<Message> thread = caller.isStaff()
                ? messages.findByTicketIdOrderByCreatedAt(ticketId)
                : messages.findByTicketIdAndInternalFalseOrderByCreatedAt(ticketId);
        Map<UUID, Person> authors = users.findAllById(thread.stream().map(Message::authorId).collect(Collectors.toSet()));
        return thread.stream().map(m -> {
            Person author = authors.get(m.authorId());
            return new MessageView(m.id(), m.authorId(), author == null ? "Unknown" : author.name(),
                    author != null && author.isStaff(), m.body(), m.internal(), m.createdAt());
        }).toList();
    }

    /** The ticket's status follows in the Ticket service, which reacts to MessagePosted (first reply, reopen). */
    @Transactional
    MessageView post(CurrentUser caller, UUID ticketId, String body, boolean internal) {
        ConversationTicket ticket = load(caller, ticketId);
        if (internal && !caller.isStaff()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only staff can write internal notes");
        }
        if (ticket.isClosed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Ticket is closed; please open a new one");
        }
        return save(caller, ticket, UUID.randomUUID(), body, internal);
    }

    /**
     * From supportflow.integration: a customer's emailed reply to ticket #number. Idempotent: the message id is the
     * email's requestId. Ignored (false) if the ticket isn't the sender's, is closed, or was already stored.
     */
    @Transactional
    boolean postFromEmail(CurrentUser customer, long number, UUID requestId, String body) {
        return tickets.findByNumber(number)
                .filter(t -> t.requesterId().equals(customer.id()) && !t.isClosed() && !messages.existsById(requestId) && !body.isBlank())
                .map(t -> save(customer, t, requestId, body, false) != null)
                .orElse(false);
    }

    private MessageView save(CurrentUser caller, ConversationTicket ticket, UUID id, String body, boolean internal) {
        UUID ticketId = ticket.id();
        Message message = messages.save(new Message(id, ticketId, caller.id(), body.trim(), internal));
        events.publishEvent(new MessagePosted(caller.tenantId(), ticketId, ticket.number(), message.id(), caller.id(),
                caller.isStaff(), internal, internal ? null : message.body(), message.createdAt()));
        return new MessageView(message.id(), caller.id(), caller.name(), caller.isStaff(), message.body(), internal,
                message.createdAt());
    }

    /** Another tenant's ticket, another customer's ticket, or one we haven't heard of: all "404". */
    private ConversationTicket load(CurrentUser caller, UUID ticketId) {
        return tickets.findById(ticketId)
                .filter(t -> caller.isStaff() || t.requesterId().equals(caller.id()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket not found"));
    }

    /** From supportflow.tickets. Idempotent: replays and duplicates write the same values again. */
    @Transactional
    void ticketCreated(UUID ticketId, long number, UUID requesterId) {
        if (!tickets.existsById(ticketId)) {
            tickets.save(new ConversationTicket(ticketId, number, requesterId, "NEW"));
        }
    }

    /**
     * TK-8: an internal note on the ticket that continues, pointing at the duplicate. Idempotent: the note's id is
     * derived from the duplicate's id, so a redelivered event finds it already there.
     */
    @Transactional
    void ticketMerged(UUID duplicateId, long duplicateNumber, UUID intoTicketId, UUID actorId) {
        UUID noteId = UUID.nameUUIDFromBytes(("merged:" + duplicateId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        tickets.findById(intoTicketId).filter(t -> !messages.existsById(noteId)).ifPresent(target -> {
            Message note = messages.save(new Message(noteId, target.id(), actorId,
                    "Ticket #" + duplicateNumber + " was merged into this ticket as a duplicate. Its messages stay on #"
                            + duplicateNumber + ".", true));
            events.publishEvent(new MessagePosted(TenantContext.current().orElseThrow(), target.id(), target.number(), noteId,
                    actorId, true, true, null, note.createdAt()));
        });
    }

    @Transactional
    void ticketStatusChanged(UUID ticketId, String status) {
        tickets.findById(ticketId).ifPresent(t -> t.status(status));
    }

    /** Retention: the Ticket service deleted the ticket; its messages and this copy go too. Idempotent. */
    @Transactional
    void ticketPurged(UUID ticketId) {
        messages.deleteAll(messages.findByTicketIdOrderByCreatedAt(ticketId));
        tickets.deleteById(ticketId);
    }
}

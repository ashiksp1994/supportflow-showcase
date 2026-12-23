package com.supportflow.tickets;

import com.supportflow.web.CustomerTier;
import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.web.CurrentUser;
import com.supportflow.web.Role;
import com.supportflow.tickets.TicketEvents.Assigned;
import com.supportflow.tickets.TicketEvents.CsatSubmitted;
import com.supportflow.tickets.TicketEvents.MessagePosted;
import com.supportflow.tickets.TicketEvents.PriorityChanged;
import com.supportflow.tickets.TicketEvents.StatusChanged;
import com.supportflow.tickets.TicketEvents.TicketCreated;
import com.supportflow.tickets.TicketEvents.TicketMerged;
import com.supportflow.tickets.TicketViews.TicketDetail;
import com.supportflow.tickets.TicketViews.TicketFilter;
import com.supportflow.tickets.TicketViews.TicketSummary;
import jakarta.persistence.criteria.Predicate;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.temporal.ChronoUnit;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * All ticket rules live here, so every endpoint (and later the AI module) gets the same checks:
 * <ul>
 *   <li>Customers open tickets, see only their own, and never see internal notes.</li>
 *   <li>Staff see every ticket of their tenant and change status, priority and assignee.</li>
 *   <li>Another tenant's tickets don't exist (@TenantId); another customer's ticket is "404", not "403".</li>
 * </ul>
 */
@Service
public class TicketService {

    private final TicketRepository tickets;
    private final TicketNumbers numbers;
    private final UserDirectory users;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final Counter opened;
    private final int demoTicketsPerDay;

    /** demoTicketsPerDay: in demo mode each ticket costs AI calls, so a visitor opens at most this many a day. */
    TicketService(TicketRepository tickets, TicketNumbers numbers, UserDirectory users, JdbcTemplate jdbc,
                  ApplicationEventPublisher events, MeterRegistry meters,
                  @Value("${supportflow.demo.enabled:false}") boolean demo,
                  @Value("${supportflow.demo.tickets-per-day:10}") int ticketsPerDay) {
        this.demoTicketsPerDay = demo ? ticketsPerDay : Integer.MAX_VALUE;
        this.tickets = tickets;
        this.numbers = numbers;
        this.jdbc = jdbc;
        this.users = users;
        this.events = events;
        // A business metric next to the technical ones: Prometheus "supportflow_tickets_opened_total"
        this.opened = Counter.builder("supportflow.tickets.opened").description("Tickets opened by customers").register(meters);
    }

    @Transactional
    public TicketDetail create(CurrentUser caller, String subject, String description) {
        if (caller.isStaff()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Tickets are opened by customers");
        }
        if (demoTicketsPerDay < Integer.MAX_VALUE && tickets.countByRequesterIdAndCreatedAtAfter(
                caller.id(), Instant.now().truncatedTo(ChronoUnit.DAYS)) >= demoTicketsPerDay) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Demo limit: " + demoTicketsPerDay + " new tickets a day. Reply on an existing one, or come back tomorrow.");
        }
        // SL-1: the tier from the local directory copy (a client added seconds ago may not be there yet: STANDARD).
        CustomerTier tier = users.findById(caller.id()).map(Person::tier).orElse(CustomerTier.STANDARD);
        Ticket ticket = tickets.save(new Ticket(numbers.next(caller.tenantId()), subject.trim(), description.trim(), caller.id(), tier));
        events.publishEvent(new TicketCreated(caller.tenantId(), ticket.id(), ticket.number(), caller.id(), ticket.subject(),
                ticket.description(), ticket.priority(), tier, ticket.createdAt()));
        opened.increment();
        return detail(ticket);
    }

    /**
     * From supportflow.integration (an email from a known customer). Idempotent by requestId (derived from the email's
     * Message-ID); a sender who is no longer a customer is ignored. Returns whether a ticket was opened.
     */
    @Transactional
    public boolean createFromEmail(UUID requestId, UUID requesterId, String subject, String body) {
        Optional<Person> sender = users.findById(requesterId).filter(p -> p.role() == Role.CUSTOMER);
        if (sender.isEmpty()
                || jdbc.update("insert into ticket_processed_messages (message_id) values (?) on conflict do nothing", requestId) == 0) {
            return false;
        }
        Person p = sender.get();
        create(new CurrentUser(p.id(), TenantContext.current().orElseThrow(), Role.CUSTOMER, p.name()),
                subject.isBlank() ? "(no subject)" : subject, body.isBlank() ? "(empty email)" : body);
        return true;
    }

    @Transactional(readOnly = true)
    public Page<TicketSummary> list(CurrentUser caller, TicketFilter filter, Pageable pageable) {
        // Build the WHERE clause from whichever filters were given (a JPA "Specification").
        Specification<Ticket> where = (root, query, cb) -> {
            List<Predicate> and = new ArrayList<>();
            if (!caller.isStaff()) {
                and.add(cb.equal(root.get("requesterId"), caller.id()));
            }
            if (filter.status() != null) {
                and.add(cb.equal(root.get("status"), filter.status()));
            }
            if (filter.priority() != null) {
                and.add(cb.equal(root.get("priority"), filter.priority()));
            }
            if (caller.isStaff() && filter.assignee() != null) {
                and.add(switch (filter.assignee()) {
                    case "me" -> cb.equal(root.get("assigneeId"), caller.id());
                    case "unassigned" -> cb.isNull(root.get("assigneeId"));
                    default -> cb.equal(root.get("assigneeId"), parseUuid(filter.assignee()));
                });
            }
            return cb.and(and.toArray(Predicate[]::new));
        };
        Page<Ticket> page = tickets.findAll(where, pageable);
        Map<UUID, Person> people = users.findAllById(page.stream()
                .flatMap(t -> Stream.of(t.requesterId(), t.assigneeId())).filter(Objects::nonNull).collect(Collectors.toSet()));
        return page.map(t -> summary(t, people));
    }

    @Transactional(readOnly = true)
    public TicketDetail get(CurrentUser caller, UUID ticketId) {
        return detail(load(caller, ticketId));
    }

    /** By the number people use ("#42"): AI assistants are asked about tickets that way (Phase 19). Same rule as by id. */
    @Transactional(readOnly = true)
    public TicketDetail getByNumber(CurrentUser caller, long number) {
        return tickets.findByNumber(number).map(t -> get(caller, t.id()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket not found"));
    }

    /** For other features attached to a ticket (attachments, AI): throws 404 if the caller may not see it. */
    @Transactional(readOnly = true)
    public void checkAccess(CurrentUser caller, UUID ticketId) {
        load(caller, ticketId);
    }

    /**
     * A message was posted in the Conversation service (supportflow.conversations). Public replies move the ticket
     * along (requirements §5.2), then SLA and email react to the same event in-process, through the outbox.
     * Call inside TenantContext. Kafka may deliver a message twice: the processed-messages table makes it count once.
     */
    @Transactional
    public void messagePosted(MessagePosted e) {
        if (jdbc.update("insert into ticket_processed_messages (message_id) values (?) on conflict do nothing", e.messageId()) == 0) {
            return;
        }
        tickets.findById(e.ticketId()).ifPresent(ticket -> {
            if (!e.internal()) {
                if (e.byStaff() && ticket.status() == TicketStatus.NEW) {
                    move(ticket, TicketStatus.OPEN, e.tenantId(), e.authorId());        // first response
                } else if (!e.byStaff() && Set.of(TicketStatus.PENDING, TicketStatus.RESOLVED).contains(ticket.status())) {
                    move(ticket, TicketStatus.OPEN, e.tenantId(), e.authorId());        // customer answered or reopened
                }
            }
            ticket.touch();
        });
        events.publishEvent(e);
    }

    /** RP-3: only the requester, only while the ticket is resolved (rating again replaces it; closed is final). */
    @Transactional
    public TicketDetail rate(CurrentUser caller, UUID ticketId, int stars, @Nullable String comment) {
        Ticket ticket = load(caller, ticketId);
        if (!ticket.requesterId().equals(caller.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the person who opened the ticket can rate it");
        }
        if (ticket.status() != TicketStatus.RESOLVED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tickets can be rated once resolved, until they are closed");
        }
        ticket.rate(stars, comment);
        events.publishEvent(new CsatSubmitted(caller.tenantId(), ticket.id(), ticket.number(), caller.id(), stars, Instant.now()));
        return detail(ticket);
    }

    @Transactional
    public TicketDetail changeStatus(CurrentUser caller, UUID ticketId, TicketStatus next) {
        requireStaff(caller);
        Ticket ticket = load(caller, ticketId);
        if (!ticket.status().canMoveTo(next)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Cannot move a ticket from " + ticket.status() + " to " + next);
        }
        move(ticket, next, caller.tenantId(), caller.id());
        return detail(ticket);
    }

    @Transactional
    public TicketDetail changePriority(CurrentUser caller, UUID ticketId, TicketPriority next) {
        requireStaff(caller);
        Ticket ticket = load(caller, ticketId);
        TicketPriority previous = ticket.priority();
        if (previous != next) {
            ticket.changePriority(next);
            events.publishEvent(new PriorityChanged(caller.tenantId(), ticketId, ticket.number(), caller.id(), previous, next, Instant.now()));
        }
        return detail(ticket);
    }

    @Transactional
    public TicketDetail assign(CurrentUser caller, UUID ticketId, @Nullable UUID assigneeId) {
        requireStaff(caller);
        if (caller.role() == Role.AGENT && assigneeId != null && !assigneeId.equals(caller.id())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Agents can only assign tickets to themselves");
        }
        if (assigneeId != null && users.findById(assigneeId).filter(Person::isStaff).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be a staff member");
        }
        Ticket ticket = load(caller, ticketId);
        ticket.assign(assigneeId);
        events.publishEvent(new Assigned(caller.tenantId(), ticketId, ticket.number(), caller.id(), assigneeId));
        if (assigneeId != null && ticket.status() == TicketStatus.NEW) {
            move(ticket, TicketStatus.OPEN, caller.tenantId(), caller.id());
        }
        return detail(ticket);
    }

    /**
     * TK-8: close a duplicate and point it at the ticket that continues. Same customer only (otherwise the merge note
     * would tell one customer about another's ticket), and neither may be closed already. Messages stay where they are:
     * they belong to the Conversation service, and the duplicate stays readable through its link.
     */
    @Transactional
    public TicketDetail merge(CurrentUser caller, UUID ticketId, long intoNumber) {
        requireStaff(caller);
        Ticket duplicate = load(caller, ticketId);
        Ticket target = tickets.findByNumber(intoNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket #" + intoNumber + " not found"));
        if (target.id().equals(duplicate.id())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A ticket can't be merged into itself");
        }
        if (!target.requesterId().equals(duplicate.requesterId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only tickets of the same customer can be merged");
        }
        if (duplicate.status() == TicketStatus.CLOSED || target.status() == TicketStatus.CLOSED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Closed tickets can't be merged");
        }
        duplicate.markMergedInto(target);
        move(duplicate, TicketStatus.CLOSED, caller.tenantId(), caller.id());
        target.touch();
        events.publishEvent(new TicketMerged(caller.tenantId(), duplicate.id(), duplicate.number(), target.id(), target.number(),
                caller.id(), Instant.now()));
        return detail(duplicate);
    }

    /** For system jobs (emails, alerts) that run without a logged-in user; the tenant must already be bound. */
    @Transactional(readOnly = true)
    public Optional<TicketRef> findRef(UUID ticketId) {
        return tickets.findById(ticketId)
                .map(t -> new TicketRef(t.id(), t.number(), t.subject(), t.description(), t.requesterId(), t.assigneeId()));
    }

    public record TicketRef(UUID id, long number, String subject, String description, UUID requesterId, @Nullable UUID assigneeId) {
    }

    /** GDPR Art. 15/20: the tickets this person opened, with their CSAT ("Download my data"; messages: Conversation). */
    @Transactional(readOnly = true)
    public List<TicketDetail> exportFor(CurrentUser caller) {
        return tickets.findByRequesterIdOrderByCreatedAt(caller.id()).stream().map(this::detail).toList();
    }

    private Ticket load(CurrentUser caller, UUID ticketId) {
        return tickets.findById(ticketId)
                .filter(t -> caller.isStaff() || t.requesterId().equals(caller.id()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket not found"));
    }

    private void move(Ticket ticket, TicketStatus next, UUID tenantId, UUID actorId) {
        TicketStatus previous = ticket.status();
        ticket.moveTo(next);
        events.publishEvent(new StatusChanged(tenantId, ticket.id(), ticket.number(), actorId, previous, next, Instant.now()));
    }

    private static void requireStaff(CurrentUser caller) {
        if (!caller.isStaff()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Staff only");
        }
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "assignee must be 'me', 'unassigned' or a user id");
        }
    }

    private TicketDetail detail(Ticket t) {
        Map<UUID, Person> people = users.findAllById(Stream.of(t.requesterId(), t.assigneeId()).filter(Objects::nonNull).toList());
        return new TicketDetail(t.id(), t.number(), t.subject(), t.description(), t.status(), t.priority(),
                t.requesterId(), nameOf(people, t.requesterId()), t.assigneeId(),
                t.assigneeId() == null ? null : nameOf(people, t.assigneeId()),
                t.createdAt(), t.updatedAt(), t.resolvedAt(), t.rating(), t.ratingComment(),
                t.tier(), t.mergedIntoId(), t.mergedIntoNumber());
    }

    private static TicketSummary summary(Ticket t, Map<UUID, Person> people) {
        return new TicketSummary(t.id(), t.number(), t.subject(), t.status(), t.priority(),
                t.requesterId(), nameOf(people, t.requesterId()), t.assigneeId(),
                t.assigneeId() == null ? null : nameOf(people, t.assigneeId()),
                t.createdAt(), t.updatedAt());
    }

    private static String nameOf(Map<UUID, Person> people, UUID id) {
        Person user = people.get(id);
        return user == null ? "Unknown" : user.name();
    }
}

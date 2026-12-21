package com.supportflow.assist;

import com.supportflow.aigateway.AiGateway;
import com.supportflow.approvals.ApprovalMode;
import com.supportflow.approvals.Approvals;
import com.supportflow.audit.AuditLog;
import com.supportflow.audit.AuditRecord;
import com.supportflow.directory.Person;
import com.supportflow.directory.UserDirectory;
import com.supportflow.tickets.TicketPriority;
import com.supportflow.tickets.TicketService;
import com.supportflow.tickets.TicketStatus;
import com.supportflow.web.CurrentUser;
import com.supportflow.web.Role;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * AI-4 summaries and AP-1..3 actions: stores TicketAnalyzed events, lets staff apply or dismiss proposals, routes
 * them through the approval policy, and carries them out. The AI never runs anything itself.
 */
@Service
class AiActions {

    static final String FEATURE = "ticket-analysis";

    /** The TicketAnalyzed event on supportflow.ai (contract: docs/events.md). */
    record Analyzed(UUID tenantId, UUID ticketId, UUID triggerId, String summary, List<Proposed> actions,
                    @Nullable String model, long inputTokens, long outputTokens) {
    }

    record Proposed(AiActionType type, @Nullable TicketPriority priority, @Nullable Integer percent, String reason,
                    List<ReplyDrafts.Citation> citations) {
    }

    record ActionView(UUID id, AiActionType type, String label, @Nullable TicketPriority priority, @Nullable Integer percent,
                      String reason, List<ReplyDrafts.Citation> citations, AiAction.Status status, ApprovalMode mode,
                      @Nullable String appliedByName, @Nullable String decidedByName, @Nullable Instant decidedAt) {
    }

    record AnalysisView(String summary, Instant createdAt, List<ActionView> actions) {
    }

    record ApprovalView(UUID id, UUID ticketId, long ticketNumber, String ticketSubject, ActionView action,
                        String requestedByName, Instant requestedAt, Approvals.Status status,
                        @Nullable String decidedByName, @Nullable Instant decidedAt, @Nullable String note) {
    }

    record ActionPolicyView(AiActionType type, String label, ApprovalMode mode, ApprovalMode defaultMode, Set<ApprovalMode> allowedModes) {
    }

    private final TicketAnalysisRepository analyses;
    private final AiActionRepository actions;
    private final Approvals approvals;
    private final TicketService tickets;
    private final UserDirectory people;
    private final AiGateway ai;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final JsonMapper json;

    AiActions(TicketAnalysisRepository analyses, AiActionRepository actions, Approvals approvals, TicketService tickets,
              UserDirectory people, AiGateway ai, AuditLog audit, ApplicationEventPublisher events, JsonMapper json) {
        this.analyses = analyses;
        this.actions = actions;
        this.approvals = approvals;
        this.tickets = tickets;
        this.people = people;
        this.ai = ai;
        this.audit = audit;
        this.events = events;
        this.json = json;
    }

    /** Call inside TenantContext. Idempotent: Kafka may deliver the same analysis twice. */
    @Transactional
    void save(Analyzed e) {
        if (analyses.existsByTicketIdAndTriggerId(e.ticketId(), e.triggerId()) || tickets.findRef(e.ticketId()).isEmpty()) {
            return;
        }
        TicketAnalysis analysis = analyses.save(new TicketAnalysis(e.ticketId(), e.triggerId(), e.summary(), e.model()));
        for (Proposed p : e.actions()) {
            if (alreadyDone(e.ticketId(), p.type())) {
                continue;
            }
            // The Python side checked these already; the database's CHECK on percent is the last line.
            actions.save(new AiAction(e.ticketId(), analysis.id(), p.type(), p.priority(), p.percent(), p.reason(),
                    json.writeValueAsString(p.citations())));
        }
        if (e.model() != null) {
            ai.recordUsage(FEATURE, e.model(), e.inputTokens(), e.outputTokens());
        }
    }

    @Transactional(readOnly = true)
    Optional<AnalysisView> latest(CurrentUser caller, UUID ticketId) {
        tickets.checkAccess(caller, ticketId);
        Map<AiActionType, ApprovalMode> modes = modes();
        return analyses.findFirstByTicketIdOrderByCreatedAtDesc(ticketId).map(a -> {
            List<AiAction> shown = actions.shownFor(ticketId, a.id());
            Map<UUID, Person> names = names(shown);
            return new AnalysisView(a.summary(), a.createdAt(), shown.stream().map(x -> view(x, modes, names)).toList());
        });
    }

    /** AP-2: runs now if the policy (or the caller's role) allows it, otherwise waits for a supervisor. */
    @Transactional
    ActionView apply(CurrentUser caller, UUID ticketId, UUID actionId) {
        AiAction action = lockOnTicket(caller, ticketId, actionId);
        ApprovalMode mode = modes().get(action.type());
        if (mode == ApprovalMode.OFF) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Your admin turned this action off");
        }
        if (mode == ApprovalMode.DIRECT || isApprover(caller)) { // supervisors are the approvers: no request to themselves
            execute(action, caller, caller);
            action.applied(caller.id(), null);
            audit.record(AuditRecord.of(caller.id(), "ai.action.applied", "ticket", ticketId, describe(action)));
        } else {
            Approvals.Request request = approvals.request(action.type().approvalKind(), action.id(),
                    describe(action), caller.id());
            action.waitFor(request.id(), caller.id());
            audit.record(AuditRecord.of(caller.id(), "ai.action.requested", "ticket", ticketId, describe(action)));
        }
        return view(action, modes(), names(List.of(action)));
    }

    @Transactional
    ActionView dismiss(CurrentUser caller, UUID ticketId, UUID actionId) {
        AiAction action = lockOnTicket(caller, ticketId, actionId);
        action.closed(AiAction.Status.DISMISSED, caller.id());
        audit.record(AuditRecord.of(caller.id(), "ai.action.dismissed", "ticket", ticketId, describe(action)));
        return view(action, modes(), names(List.of(action)));
    }

    @Transactional(readOnly = true)
    List<ApprovalView> approvals(boolean pending) {
        return approvalViews(pending ? approvals.pending() : approvals.recentlyDecided());
    }

    /**
     * Decision and action in ONE transaction: if the action fails (say the ticket was closed meanwhile), the decision
     * rolls back too and the request stays pending. Two supervisors at once: Approvals.decide lets only one through.
     */
    @Transactional
    ApprovalView decide(CurrentUser caller, UUID approvalId, boolean approve, @Nullable String note) {
        Approvals.Request request = approvals.decide(approvalId, approve, caller.id(), note);
        AiAction action = actions.lock(request.subjectId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Not an AI action request"));
        if (approve) {
            Person requester = people.findById(request.requestedBy())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "The requester no longer exists"));
            execute(action, new CurrentUser(requester.id(), caller.tenantId(), requester.role(), requester.name()), caller);
            action.applied(request.requestedBy(), caller.id());
        } else {
            action.closed(AiAction.Status.REJECTED, caller.id());
        }
        audit.record(AuditRecord.of(caller.id(), approve ? "ai.action.approved" : "ai.action.rejected", "ticket",
                action.ticketId(), describe(action) + (note == null || note.isBlank() ? "" : " (" + note + ")")));
        return approvalViews(List.of(request)).getFirst();
    }

    @Transactional(readOnly = true)
    List<ActionPolicyView> policies() {
        Map<AiActionType, ApprovalMode> modes = modes();
        return Arrays.stream(AiActionType.values())
                .map(t -> new ActionPolicyView(t, t.label, modes.get(t), t.defaultMode, t.allowedModes)).toList();
    }

    /** AP-3: the ticket admin picks who must agree, per action type. */
    @Transactional
    List<ActionPolicyView> setPolicy(CurrentUser caller, AiActionType type, ApprovalMode mode) {
        if (!type.allowedModes.contains(mode)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, type.label + " can't be set to " + mode);
        }
        approvals.setMode(type.approvalKind(), mode, caller.id());
        audit.record(AuditRecord.of(caller.id(), "ai.policy.changed", "ai-action", type.name(), "mode " + mode));
        return policies();
    }

    /**
     * What each type does to the ticket. {@code actor} is whose name it runs under (the agent who applied it, so the
     * ticket's history says who); {@code approver} who allowed it (the same person when no approval was needed).
     */
    private void execute(AiAction action, CurrentUser actor, CurrentUser approver) {
        UUID ticketId = action.ticketId();
        switch (action.type()) {
            case SET_PRIORITY -> tickets.changePriority(actor, ticketId, requireNonNull(action.priority()));
            case SET_PENDING -> tickets.changeStatus(actor, ticketId, TicketStatus.PENDING);
            case ESCALATE -> tickets.assign(approver, ticketId, approver.id()); // the supervisor who approved takes it
            case SERVICE_CREDIT -> { } // recorded and announced below; billing is outside SupportFlow
        }
        long number = tickets.findRef(ticketId).orElseThrow().number();
        events.publishEvent(new AiActionEvents.AiActionApplied(actor.tenantId(), ticketId, number, action.id(),
                action.type().name(), action.priority() == null ? null : action.priority().name(), action.percent(),
                actor.id(), approver.id(), Instant.now()));
    }

    /**
     * One credit and one escalation per ticket: the AI sees every new customer message afresh and would otherwise
     * propose the same credit again after it was granted (seen in the first live run).
     */
    private boolean alreadyDone(UUID ticketId, AiActionType type) {
        return (type == AiActionType.SERVICE_CREDIT || type == AiActionType.ESCALATE) && actions.existsByTicketIdAndTypeAndStatusIn(
                ticketId, type, List.of(AiAction.Status.APPLIED, AiAction.Status.WAITING_APPROVAL));
    }

    private AiAction lockOnTicket(CurrentUser caller, UUID ticketId, UUID actionId) {
        tickets.checkAccess(caller, ticketId);
        AiAction action = actions.lock(actionId).filter(a -> a.ticketId().equals(ticketId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such action"));
        if (action.status() != AiAction.Status.PROPOSED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This action is already " + action.status().name().toLowerCase().replace('_', ' '));
        }
        return action;
    }

    private Map<AiActionType, ApprovalMode> modes() {
        Map<String, ApprovalMode> set = approvals.modes();
        return Arrays.stream(AiActionType.values())
                .collect(Collectors.toMap(Function.identity(), t -> set.getOrDefault(t.approvalKind(), t.defaultMode)));
    }

    private static boolean isApprover(CurrentUser caller) {
        return caller.role() == Role.SUPERVISOR || caller.role() == Role.TENANT_ADMIN;
    }

    private static String describe(AiAction a) {
        return switch (a.type()) {
            case SET_PRIORITY -> "Priority to " + a.priority();
            case SET_PENDING -> "Set to pending";
            case ESCALATE -> "Escalate to a supervisor";
            case SERVICE_CREDIT -> a.percent() + "% service credit";
        };
    }

    private List<ApprovalView> approvalViews(List<Approvals.Request> requests) {
        Map<UUID, AiAction> byId = actions.findByIdIn(requests.stream().map(Approvals.Request::subjectId).toList())
                .stream().collect(Collectors.toMap(AiAction::id, Function.identity()));
        Set<UUID> ids = new HashSet<>();
        requests.forEach(r -> { ids.add(r.requestedBy()); if (r.decidedBy() != null) ids.add(r.decidedBy()); });
        Map<UUID, Person> names = people.findAllById(ids);
        names.putAll(names(byId.values()));
        Map<AiActionType, ApprovalMode> modes = modes();
        return requests.stream().filter(r -> byId.containsKey(r.subjectId())).map(r -> {
            AiAction a = byId.get(r.subjectId());
            var ticket = tickets.findRef(a.ticketId()).orElseThrow();
            return new ApprovalView(r.id(), a.ticketId(), ticket.number(), ticket.subject(), view(a, modes, names),
                    nameOf(names, r.requestedBy()), r.requestedAt(), r.status(),
                    r.decidedBy() == null ? null : nameOf(names, r.decidedBy()), r.decidedAt(), r.note());
        }).toList();
    }

    private Map<UUID, Person> names(Collection<AiAction> list) {
        Set<UUID> ids = new HashSet<>();
        list.forEach(a -> { if (a.appliedBy() != null) ids.add(a.appliedBy()); if (a.decidedBy() != null) ids.add(a.decidedBy()); });
        return new java.util.HashMap<>(people.findAllById(ids));
    }

    private ActionView view(AiAction a, Map<AiActionType, ApprovalMode> modes, Map<UUID, Person> names) {
        List<ReplyDrafts.Citation> citations = json.readValue(a.citations(), new TypeReference<>() {
        });
        return new ActionView(a.id(), a.type(), a.type().label, a.priority(), a.percent(), a.reason(), citations,
                a.status(), modes.get(a.type()), a.appliedBy() == null ? null : nameOf(names, a.appliedBy()),
                a.decidedBy() == null ? null : nameOf(names, a.decidedBy()), a.decidedAt());
    }

    private static String nameOf(Map<UUID, Person> names, UUID id) {
        Person p = names.get(id);
        return p == null ? "Unknown user" : p.name();
    }

    private static <T> T requireNonNull(@Nullable T value) {
        if (value == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "The proposal is incomplete");
        return value;
    }
}

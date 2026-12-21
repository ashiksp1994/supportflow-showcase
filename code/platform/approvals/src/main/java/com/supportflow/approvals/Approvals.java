package com.supportflow.approvals;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Policies and requests of the current tenant. Bind TenantContext first. */
@Service
public class Approvals {

    public enum Status { PENDING, APPROVED, REJECTED }

    public record Request(UUID id, String kind, UUID subjectId, String description, UUID requestedBy, Instant requestedAt,
                          Status status, @Nullable UUID decidedBy, @Nullable Instant decidedAt, @Nullable String note) {
    }

    private final ApprovalPolicyRepository policies;
    private final ApprovalRequestRepository requests;

    Approvals(ApprovalPolicyRepository policies, ApprovalRequestRepository requests) {
        this.policies = policies;
        this.requests = requests;
    }

    /** The mode set for each kind; kinds nobody has set yet are missing (the caller knows their defaults). */
    @Transactional(readOnly = true)
    public Map<String, ApprovalMode> modes() {
        return policies.findAll().stream().collect(Collectors.toMap(ApprovalPolicy::kind, ApprovalPolicy::mode));
    }

    @Transactional
    public void setMode(String kind, ApprovalMode mode, UUID by) {
        policies.findByKind(kind).ifPresentOrElse(p -> p.set(mode, by), () -> policies.save(new ApprovalPolicy(kind, mode, by)));
    }

    @Transactional
    public Request request(String kind, UUID subjectId, String description, UUID requestedBy) {
        return requests.save(new ApprovalRequest(kind, subjectId, description, requestedBy)).toView();
    }

    @Transactional(readOnly = true)
    public List<Request> pending() {
        return requests.findByStatusOrderByRequestedAtAsc(Status.PENDING).stream().map(ApprovalRequest::toView).toList();
    }

    /** The newest 50 decided requests: what was approved or rejected lately. */
    @Transactional(readOnly = true)
    public List<Request> recentlyDecided() {
        return requests.findTop50ByStatusNotOrderByDecidedAtDesc(Status.PENDING).stream().map(ApprovalRequest::toView).toList();
    }

    /**
     * Decides a pending request once. Run the approved work in the same transaction as this call: if that work
     * fails, the decision is rolled back too and the request stays pending.
     *
     * @throws ResponseStatusException 404 unknown request, 409 already decided
     */
    @Transactional
    public Request decide(UUID requestId, boolean approve, UUID decidedBy, @Nullable String note) {
        if (!requests.existsById(requestId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such approval request");
        }
        if (requests.decide(requestId, approve ? Status.APPROVED : Status.REJECTED, decidedBy, Instant.now(), note) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This request was already decided");
        }
        return requests.findById(requestId).orElseThrow().toView();
    }
}

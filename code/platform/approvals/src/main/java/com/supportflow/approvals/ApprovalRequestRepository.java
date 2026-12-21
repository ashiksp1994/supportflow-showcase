package com.supportflow.approvals;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

interface ApprovalRequestRepository extends JpaRepository<ApprovalRequest, UUID> {

    List<ApprovalRequest> findByStatusOrderByRequestedAtAsc(Approvals.Status status);

    List<ApprovalRequest> findTop50ByStatusNotOrderByDecidedAtDesc(Approvals.Status status);

    /**
     * The state machine in one statement: only a PENDING request changes, so of two supervisors deciding at the same
     * moment exactly one gets 1 here, the other 0 (the row lock makes the second UPDATE wait, then see APPROVED).
     * The tenant filter (Hibernate adds it to JPQL) keeps this inside the caller's tenant.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ApprovalRequest r set r.status = :to, r.decidedBy = :by, r.decidedAt = :at, r.note = :note "
            + "where r.id = :id and r.status = com.supportflow.approvals.Approvals.Status.PENDING")
    int decide(UUID id, Approvals.Status to, UUID by, Instant at, @Nullable String note);
}

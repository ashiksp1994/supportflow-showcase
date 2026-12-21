package com.supportflow.assist;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface AiActionRepository extends JpaRepository<AiAction, UUID> {

    /** SELECT ... FOR UPDATE: a second Apply on the same action waits here, then sees it is no longer PROPOSED. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AiAction a where a.id = :id")
    Optional<AiAction> lock(UUID id);

    /** The newest analysis's proposals, plus older ones still waiting for approval. */
    @Query("select a from AiAction a where a.ticketId = :ticketId and (a.analysisId = :analysisId "
            + "or a.status = com.supportflow.assist.AiAction.Status.WAITING_APPROVAL) order by a.createdAt")
    List<AiAction> shownFor(UUID ticketId, UUID analysisId);

    List<AiAction> findByIdIn(Collection<UUID> ids);

    boolean existsByTicketIdAndTypeAndStatusIn(UUID ticketId, AiActionType type, Collection<AiAction.Status> statuses);
}

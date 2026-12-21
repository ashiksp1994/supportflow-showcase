package com.supportflow.assist;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface ReplyDraftRepository extends JpaRepository<ReplyDraft, UUID> {

    boolean existsByTicketIdAndTriggerId(UUID ticketId, UUID triggerId);

    Optional<ReplyDraft> findFirstByTicketIdOrderByCreatedAtDesc(UUID ticketId);
}

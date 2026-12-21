package com.supportflow.assist;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface TicketAnalysisRepository extends JpaRepository<TicketAnalysis, UUID> {

    boolean existsByTicketIdAndTriggerId(UUID ticketId, UUID triggerId);

    Optional<TicketAnalysis> findFirstByTicketIdOrderByCreatedAtDesc(UUID ticketId);
}

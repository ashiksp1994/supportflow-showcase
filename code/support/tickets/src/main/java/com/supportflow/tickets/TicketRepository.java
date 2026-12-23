package com.supportflow.tickets;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

/** JpaSpecificationExecutor: lets the queue build its WHERE clause from whichever filters were sent. */
interface TicketRepository extends JpaRepository<Ticket, UUID>, JpaSpecificationExecutor<Ticket> {

    long countByRequesterIdAndCreatedAtAfter(UUID requesterId, java.time.Instant since);

    java.util.Optional<Ticket> findByNumber(long number);

    java.util.List<Ticket> findByRequesterIdOrderByCreatedAt(UUID requesterId);
}

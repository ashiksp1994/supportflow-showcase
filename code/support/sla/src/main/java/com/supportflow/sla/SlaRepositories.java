package com.supportflow.sla;

import com.supportflow.tickets.TicketPriority;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface SlaPolicyRepository extends JpaRepository<SlaPolicy, UUID> {

    Optional<SlaPolicy> findByPriority(TicketPriority priority);
}

interface SlaTimerRepository extends JpaRepository<SlaTimer, UUID> {

    List<SlaTimer> findByTicketId(UUID ticketId);

    List<SlaTimer> findByTicketIdIn(Collection<UUID> ticketIds);
}

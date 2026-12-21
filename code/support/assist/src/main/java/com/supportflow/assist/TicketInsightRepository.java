package com.supportflow.assist;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface TicketInsightRepository extends JpaRepository<TicketInsight, UUID> {
}

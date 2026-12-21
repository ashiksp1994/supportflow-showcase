package com.supportflow.conversation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

interface ConversationTicketRepository extends JpaRepository<ConversationTicket, UUID> {

    Optional<ConversationTicket> findByNumber(long number);   // numbers are per company; the tenant filter applies
}

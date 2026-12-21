package com.supportflow.conversation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface MessageRepository extends JpaRepository<Message, UUID> {

    List<Message> findByTicketIdOrderByCreatedAt(UUID ticketId);

    /** Customers' view: the internal notes are filtered out in SQL, so they never even reach the JVM. */
    List<Message> findByTicketIdAndInternalFalseOrderByCreatedAt(UUID ticketId);
}

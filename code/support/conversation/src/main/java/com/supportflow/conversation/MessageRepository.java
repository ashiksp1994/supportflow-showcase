package com.supportflow.conversation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface MessageRepository extends JpaRepository<Message, UUID> {

    /** GDPR export: what the person wrote, plus the public replies on tickets they opened. */
    @org.springframework.data.jpa.repository.Query("""
            select m from Message m where m.authorId = :person
               or (m.internal = false and m.ticketId in (select t.id from ConversationTicket t where t.requesterId = :person))
            order by m.createdAt""")
    List<Message> findAllConcerning(UUID person);

    List<Message> findByTicketIdOrderByCreatedAt(UUID ticketId);

    /** Customers' view: the internal notes are filtered out in SQL, so they never even reach the JVM. */
    List<Message> findByTicketIdAndInternalFalseOrderByCreatedAt(UUID ticketId);
}

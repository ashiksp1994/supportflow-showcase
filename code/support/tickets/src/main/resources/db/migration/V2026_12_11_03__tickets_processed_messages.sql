-- MessagePosted events from Conversation already handled (Kafka delivers at least once): a duplicate is skipped.
create table ticket_processed_messages (
    message_id uuid primary key
);

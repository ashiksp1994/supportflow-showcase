"""Kafka in, Kafka out. Reads supportflow.tickets (TicketCreated) and supportflow.conversations (MessagePosted, from the
Conversation service), keeps the read model, publishes ReplyDraftSuggested and TicketAnalyzed to supportflow.ai.

Delivery is at-least-once: the offset is committed only after a message is fully handled, so a crash means the
message comes again. Handling is idempotent (inserts ignore duplicates, drafted_at and analyzed_at stop a second LLM
call), and the Java side ignores a duplicate draft or analysis for the same trigger.
"""

import json
import logging
import time
from datetime import UTC, datetime, timedelta
from uuid import UUID

from confluent_kafka import Consumer, KafkaException, Message, Producer, TopicPartition
from confluent_kafka.admin import AdminClient, NewTopic
from opentelemetry import metrics, trace
from opentelemetry.trace import SpanKind, Status, StatusCode
from psycopg_pool import ConnectionPool

from .config import Settings
from .telemetry import kafka_context, kafka_headers
from .analysis import analyze_ticket
from .drafting import Searcher, Turn, draft_reply
from .llm import ChatModel

log = logging.getLogger(__name__)
tracer = trace.get_tracer("intelligence")
_meter = metrics.get_meter("intelligence")
DRAFTS = _meter.create_counter("supportflow.ai.drafts", description="Reply drafts, by outcome (DRAFTED, NO_MATCH, ...)")
ANALYSES = _meter.create_counter("supportflow.ai.analyses", description="Ticket analyses (summary + proposed actions)")
TOKENS = _meter.create_counter("supportflow.ai.tokens", unit="{token}", description="Model tokens, by direction")

TICKETS = "supportflow.tickets"
CONVERSATIONS = "supportflow.conversations"
AI = "supportflow.ai"
DEAD_LETTERS = "supportflow.tickets.dlt"
GROUP = "intelligence"
MAX_BACKOFF_SECONDS = 60
# The message itself is broken (not JSON, a field missing or malformed): retrying can't help, park it.
# Anything else (Knowledge down, model API errors, database hiccups) is an outage: keep retrying the same
# message, so nothing is lost and the ticket's later events still come after it.
BROKEN_MESSAGE = (ValueError, KeyError, TypeError)  # json.JSONDecodeError is a ValueError


def ensure_topics(bootstrap: str) -> None:
    """This service owns supportflow.ai and the dead-letter topic, so it creates them (like Java's NewTopic beans)."""
    admin = AdminClient({"bootstrap.servers": bootstrap})
    existing = admin.list_topics(timeout=10).topics
    wanted = [NewTopic(t, num_partitions=3) for t in (AI, DEAD_LETTERS) if t not in existing]
    for topic, future in admin.create_topics(wanted).items() if wanted else []:
        try:
            future.result()
        except KafkaException as e:  # another instance created it first
            log.info("Topic %s: %s", topic, e)


class TicketEventProcessor:
    def __init__(self, settings: Settings, pool: ConnectionPool, knowledge: Searcher, llm: ChatModel):
        self._settings = settings
        self._pool = pool
        self._knowledge = knowledge
        self._llm = llm
        self._consumer = Consumer({
            "bootstrap.servers": settings.kafka_bootstrap,
            "group.id": GROUP,                 # instances of this service share the partitions
            "enable.auto.commit": False,       # we commit after handling, not on a timer
            "auto.offset.reset": "earliest",   # a new group reads the whole topic: builds the full read model
            # Look for new topics every 30 s (default 5 min): the Java services create the topics this service reads,
            # possibly after it has subscribed (e.g. a fresh dev broker).
            "topic.metadata.refresh.interval.ms": 30_000,
        })
        # Idempotent producer: broker drops duplicates caused by the producer's own retries.
        self._producer = Producer({"bootstrap.servers": settings.kafka_bootstrap, "enable.idempotence": True})
        self._consumer.subscribe([TICKETS, CONVERSATIONS])
        self._failures = 0

    def poll_once(self, timeout: float = 1.0) -> bool:
        """Handles at most one message; returns whether there was one."""
        msg = self._consumer.poll(timeout)
        if msg is None:
            return False
        if msg.error():
            log.warning("Kafka: %s", msg.error())
            return False
        # Continue the trace of whoever sent the record (its "traceparent" header): the HTTP request that posted the
        # message, through Ticket or Conversation, now spans into this service and on to Knowledge and the model.
        with tracer.start_as_current_span(f"{msg.topic()} process", context=kafka_context(msg.headers()),
                                          kind=SpanKind.CONSUMER, attributes={
                                              "messaging.system": "kafka", "messaging.destination.name": msg.topic(),
                                              "messaging.kafka.offset": msg.offset()}) as span:
            return self._process(msg, span)

    def _process(self, msg: Message, span: trace.Span) -> bool:
        try:
            self._handle(msg)
        except BROKEN_MESSAGE as e:
            span.record_exception(e)
            span.set_status(Status(StatusCode.ERROR, "moved to dead letters"))
            log.exception("Unreadable event at %s[%d]@%d; moved to %s", msg.topic(), msg.partition(), msg.offset(), DEAD_LETTERS)
            self._dead_letter(msg, e)
        except Exception as e:
            span.record_exception(e)
            span.set_status(Status(StatusCode.ERROR))
            self._failures += 1
            wait = min(MAX_BACKOFF_SECONDS, 2 ** self._failures)
            log.exception("Event at %s[%d]@%d failed (%d in a row); retrying in %ds",
                          msg.topic(), msg.partition(), msg.offset(), self._failures, wait)
            # Not committed: rewind so the next poll returns this same message.
            self._consumer.seek(TopicPartition(msg.topic(), msg.partition(), msg.offset()))
            time.sleep(wait)
            return True
        self._failures = 0
        self._consumer.commit(message=msg, asynchronous=False)
        return True

    def close(self) -> None:
        self._consumer.close()  # leaves the group now, so its partitions move to other instances at once
        self._producer.flush(10)

    def _handle(self, msg: Message) -> None:
        event_type = dict(msg.headers() or []).get("eventType", b"").decode()
        e = json.loads(msg.value())
        tenant, ticket = UUID(e["tenantId"]), UUID(e["ticketId"])
        with self._pool.connection() as conn:
            if event_type == "TicketCreated":
                conn.execute("insert into ticket (ticket_id, tenant_id, number, subject, created_at, requester_id, tier) "
                             "values (%s, %s, %s, %s, %s, %s, %s) on conflict do nothing",
                             (ticket, tenant, e["number"], e["subject"], e["at"], e["requesterId"], e.get("tier")))
                message_id = ticket  # the opening description counts as the first customer message
                conn.execute("insert into message (id, ticket_id, by_staff, body, at) values (%s, %s, false, %s, %s) "
                             "on conflict do nothing", (message_id, ticket, e["description"], e["at"]))
            elif event_type == "MessagePosted" and not e["internal"]:
                message_id = UUID(e["messageId"])
                # Tickets from before this service existed aren't in the read model: nothing to attach to. (The two
                # topics aren't ordered against each other, but a message can only be posted after Conversation saw
                # TicketCreated, so in practice TicketCreated is read first.)
                conn.execute("insert into message (id, ticket_id, by_staff, body, at) "
                             "select %s, %s, %s, %s, %s where exists (select 1 from ticket where ticket_id = %s) "
                             "on conflict do nothing", (message_id, ticket, e["byStaff"], e["body"], e["at"], ticket))
                if e["byStaff"]:
                    return
            elif event_type == "TicketPurged":  # retention: the Ticket service deleted it, so this copy goes too
                conn.execute("delete from message where ticket_id = %s", (ticket,))
                conn.execute("delete from ticket where ticket_id = %s", (ticket,))
                return
            else:
                return  # other ticket events don't matter here
        self._draft(tenant, ticket, message_id)
        self._analyze(tenant, ticket, message_id)

    def _context(self, message_id: UUID, done_column: str) -> tuple[dict, list[Turn], list[str]] | None:
        """The message's ticket, the conversation up to it and the customer's history; None if there's nothing to do."""
        with self._pool.connection() as conn:
            row = conn.execute(f"select m.at, m.{done_column} as done, t.* from message m join ticket t using (ticket_id) "
                               "where m.id = %s", (message_id,)).fetchone()
            if row is None or row["done"] is not None:
                return None
            if row["at"] < datetime.now(UTC) - timedelta(minutes=self._settings.max_age_minutes):
                return None  # replaying history: keep the read model, skip the LLM
            turns = [Turn(r["by_staff"], r["body"]) for r in conn.execute(
                "select by_staff, body from message where ticket_id = %s and at <= %s order by at",
                (row["ticket_id"], row["at"]))]
            # AI-7: only the same tenant AND the same customer (both in the where clause), newest 3, no personal data.
            history = [f"{r['subject']}: {r['summary']}" if r["summary"] else r["subject"] for r in conn.execute(
                "select subject, summary from ticket where tenant_id = %s and requester_id = %s and ticket_id <> %s "
                "order by created_at desc limit 3", (row["tenant_id"], row["requester_id"], row["ticket_id"]))
            ] if row["requester_id"] else []
        return row, turns, history

    def _publish(self, ticket: UUID, event_type: str, event: dict) -> None:
        self._producer.produce(AI, key=str(ticket), value=json.dumps(event).encode(),
                               headers={"eventType": event_type.encode(), **kafka_headers()})
        if self._producer.flush(10):
            raise RuntimeError(f"Kafka did not confirm {event_type}")

    def _analyze(self, tenant: UUID, ticket: UUID, message_id: UUID) -> None:
        context = self._context(message_id, "analyzed_at")
        if context is None:
            return
        row, turns, history = context
        result = analyze_ticket(tenant, row["subject"], turns, self._knowledge, self._llm,
                                self._settings.min_similarity, history, row["tier"])
        self._publish(ticket, "TicketAnalyzed", {
            "tenantId": str(tenant), "ticketId": str(ticket), "triggerId": str(message_id),
            "summary": result.summary, "actions": result.actions,
            "model": result.model, "inputTokens": result.input_tokens, "outputTokens": result.output_tokens,
            "at": datetime.now(UTC).isoformat(),
        })
        with self._pool.connection() as conn:
            conn.execute("update message set analyzed_at = now() where id = %s", (message_id,))
            conn.execute("update ticket set summary = %s where ticket_id = %s", (result.summary, ticket))
        ANALYSES.add(1)
        TOKENS.add(result.input_tokens, {"direction": "input"})
        TOKENS.add(result.output_tokens, {"direction": "output"})

    def _draft(self, tenant: UUID, ticket: UUID, message_id: UUID) -> None:
        context = self._context(message_id, "drafted_at")
        if context is None:
            return
        row, turns, history = context
        # No transaction or connection is held during the slow HTTP + LLM calls.
        draft = draft_reply(tenant, row["subject"], turns, self._knowledge, self._llm, self._settings.min_similarity,
                            history, row["tier"])
        event = {
            "tenantId": str(tenant), "ticketId": str(ticket), "triggerId": str(message_id),
            "outcome": draft.outcome, "reply": draft.reply, "citations": draft.citations,
            "model": draft.model, "inputTokens": draft.input_tokens, "outputTokens": draft.output_tokens,
            "at": datetime.now(UTC).isoformat(),
        }
        self._publish(ticket, "ReplyDraftSuggested", event)
        with self._pool.connection() as conn:
            conn.execute("update message set drafted_at = now() where id = %s", (message_id,))
        DRAFTS.add(1, {"outcome": draft.outcome})
        TOKENS.add(draft.input_tokens or 0, {"direction": "input"})
        TOKENS.add(draft.output_tokens or 0, {"direction": "output"})

    def _dead_letter(self, msg: Message, error: Exception) -> None:
        """Parks a message that keeps failing, so it doesn't block its partition. Inspect and replay by hand."""
        headers = list(msg.headers() or []) + [("error", repr(error)[:1000].encode()),
                                               ("source", f"{msg.topic()}[{msg.partition()}]@{msg.offset()}".encode())]
        self._producer.produce(DEAD_LETTERS, key=msg.key(), value=msg.value(), headers=headers)
        self._producer.flush(10)

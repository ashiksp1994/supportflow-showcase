import json
import uuid
from datetime import UTC, datetime, timedelta

import pytest
from confluent_kafka import Consumer, Producer

from intelligence import consumer as consumer_module
from intelligence.config import Settings
from intelligence.consumer import AI, CONVERSATIONS, DEAD_LETTERS, TICKETS, TicketEventProcessor, ensure_topics
from intelligence.db import migrate, open_pool
from intelligence.llm import FakeModel

TENANT, TICKET = uuid.uuid4(), uuid.uuid4()
HIT = {"articleId": str(uuid.uuid4()), "title": "Refunds", "heading": "Policy",
       "content": "Refunds take 5-10 business days.", "score": 0.03, "similarity": 0.8}


class StubSearch:
    down = False

    def search(self, tenant_id, query, limit):
        assert tenant_id == TENANT
        if self.down:
            raise ConnectionError("knowledge service down")
        return [HIT]


class CountingModel(FakeModel):
    calls = 0

    def complete(self, system, user):
        self.calls += 1
        return super().complete(system, user)

    def analyze(self, system, user):
        self.analyzed = user  # the last analysis prompt, to check what the model was shown
        return super().analyze(system, user)


@pytest.fixture(scope="module")
def setup(database_url, kafka_bootstrap):
    settings = Settings(database_url=database_url, client_secret="unused", kafka_bootstrap=kafka_bootstrap)
    migrate(database_url)
    ensure_topics(kafka_bootstrap)
    # In production the Java services create the topics they write to; here they must exist before we subscribe.
    from confluent_kafka.admin import AdminClient, NewTopic
    admin = AdminClient({"bootstrap.servers": kafka_bootstrap})
    missing = [NewTopic(t, num_partitions=1) for t in (TICKETS, CONVERSATIONS) if t not in admin.list_topics(timeout=10).topics]
    for future in (admin.create_topics(missing).values() if missing else []):
        future.result()
    pool = open_pool(database_url)
    model = CountingModel()
    search = StubSearch()
    processor = TicketEventProcessor(settings, pool, search, model)
    out = Consumer({"bootstrap.servers": kafka_bootstrap, "group.id": "test", "auto.offset.reset": "earliest"})
    out.subscribe([AI, DEAD_LETTERS])
    producer = Producer({"bootstrap.servers": kafka_bootstrap})
    yield processor, model, out, producer, search
    processor.close()
    out.close()
    pool.close()


def send(producer, event_type, payload, raw=None, headers=None):
    value = raw if raw is not None else json.dumps({"tenantId": str(TENANT), "ticketId": str(TICKET), **payload}).encode()
    topic = CONVERSATIONS if event_type == "MessagePosted" else TICKETS  # as the Java services publish them
    producer.produce(topic, key=str(TICKET), value=value, headers={"eventType": event_type.encode(), **(headers or {})})
    producer.flush()


def handle_next(processor):
    for _ in range(30):  # the first poll also joins the group, which takes a moment
        if processor.poll_once(1.0):
            return
    raise AssertionError("no event arrived")


def by_type(messages):
    """{eventType: decoded event} for the published messages (one of each type expected)."""
    return {h["eventType"].decode(): json.loads(v) for _, h, v in messages}


def published(out, count):
    got = []
    for _ in range(30):
        msg = out.poll(1.0)
        if msg and not msg.error():
            got.append((msg.topic(), dict(msg.headers() or []), msg.value()))
        if len(got) == count:
            return got
    raise AssertionError(f"expected {count} messages, got {got}")


def now():
    return datetime.now(UTC).isoformat()


def test_customer_messages_get_grounded_drafts_once(setup, monkeypatch):
    processor, model, out, producer, _ = setup
    created = {"number": 7, "requesterId": str(uuid.uuid4()), "subject": "Refund", "description": "Where is my refund?",
               "priority": "NORMAL", "at": now()}
    send(producer, "TicketCreated", created)
    handle_next(processor)
    messages = published(out, 2)
    assert {topic for topic, _, _ in messages} == {AI}
    events = by_type(messages)
    draft = events["ReplyDraftSuggested"]
    assert draft["triggerId"] == str(TICKET) and draft["outcome"] == "DRAFTED"
    assert draft["citations"][0]["articleId"] == HIT["articleId"] and "[1]" in draft["reply"]
    analysis = events["TicketAnalyzed"]  # the fake model: summary = the message, "refund" + a policy = a credit
    assert analysis["triggerId"] == str(TICKET) and analysis["summary"] == "Where is my refund?"
    assert [(a["type"], a["percent"]) for a in analysis["actions"]] == [("SERVICE_CREDIT", 10)]

    send(producer, "TicketCreated", created)  # redelivered: no second model call, no second draft
    handle_next(processor)
    assert model.calls == 1

    message = {"number": 7, "authorId": str(uuid.uuid4()), "at": now()}
    send(producer, "MessagePosted", {**message, "messageId": str(uuid.uuid4()), "byStaff": True, "internal": False, "body": "Checking"})
    send(producer, "MessagePosted", {**message, "messageId": str(uuid.uuid4()), "byStaff": True, "internal": True, "body": None})
    old = (datetime.now(UTC) - timedelta(days=1)).isoformat()
    send(producer, "MessagePosted", {**message, "at": old, "messageId": str(uuid.uuid4()), "byStaff": False, "internal": False, "body": "Old"})
    reply_id = str(uuid.uuid4())
    send(producer, "MessagePosted", {**message, "messageId": reply_id, "byStaff": False, "internal": False, "body": "Still nothing"})
    for _ in range(4):
        handle_next(processor)
    events = by_type(published(out, 2))  # only the fresh customer reply gets a draft and an analysis
    assert {e["triggerId"] for e in events.values()} == {reply_id}
    assert model.calls == 2


def test_an_outage_retries_the_same_message_instead_of_dropping_it(setup, monkeypatch):
    processor, _, out, producer, search = setup
    waits = []
    monkeypatch.setattr(consumer_module.time, "sleep", waits.append)
    search.down = True
    message = {"number": 7, "authorId": str(uuid.uuid4()), "at": now(), "byStaff": False, "internal": False}
    reply_id = str(uuid.uuid4())
    send(producer, "MessagePosted", {**message, "messageId": reply_id, "body": "Hello?"})
    handle_next(processor)
    handle_next(processor)
    assert waits == [2, 4]  # backing off, same message each time
    search.down = False
    handle_next(processor)
    events = by_type(published(out, 2))
    assert {e["triggerId"] for e in events.values()} == {reply_id}


def test_poison_message_goes_to_dead_letters(setup):
    processor, _, out, producer, _ = setup
    send(producer, "TicketCreated", None, raw=b"not json")
    handle_next(processor)
    [(topic, headers, value)] = published(out, 1)
    assert topic == DEAD_LETTERS and value == b"not json" and b"JSONDecodeError" in headers["error"]


def test_the_draft_continues_the_trace_of_the_message_that_caused_it(setup):
    processor, _, out, producer, _ = setup
    trace_id = uuid.uuid4().hex  # W3C traceparent, as the Java services send it: version-traceId-spanId-flags
    message = {"number": 7, "authorId": str(uuid.uuid4()), "at": now(), "byStaff": False, "internal": False}
    send(producer, "MessagePosted", {**message, "messageId": str(uuid.uuid4()), "body": "Any update?"},
         headers={"traceparent": f"00-{trace_id}-{'1' * 16}-01".encode()})
    handle_next(processor)
    for _, headers, _ in published(out, 2):
        assert headers["traceparent"].decode().split("-")[1] == trace_id


def test_history_comes_only_from_the_same_customer(setup):
    """AI-7: the analysis of a new ticket sees the same customer's earlier tickets, never another customer's."""
    processor, model, out, producer, _ = setup
    me, someone_else = str(uuid.uuid4()), str(uuid.uuid4())

    def open_ticket(requester, subject, text, tier=None):
        ticket = uuid.uuid4()
        event = {"tenantId": str(TENANT), "ticketId": str(ticket), "number": 8, "requesterId": requester,
                 "subject": subject, "description": text, "priority": "NORMAL", "at": now()}
        value = json.dumps(event | ({"tier": tier} if tier else {})).encode()  # events from before SL-1 have no tier
        producer.produce(TICKETS, key=str(ticket), value=value, headers={"eventType": b"TicketCreated"})
        producer.flush()
        handle_next(processor)
        published(out, 2)

    open_ticket(me, "Login broken", "I cannot log in since Monday")
    open_ticket(someone_else, "Secret project", "Our merger plans leak")
    assert "<customer_plan>" not in model.analyzed
    open_ticket(me, "Invoice", "Wrong VAT on my invoice", tier="ENTERPRISE")
    assert "<customer_plan>ENTERPRISE</customer_plan>" in model.analyzed  # SL-1: the plan reaches the prompt
    assert "Login broken: I cannot log in since Monday" in model.analyzed
    assert "Secret project" not in model.analyzed and "merger" not in model.analyzed


def test_a_purged_ticket_leaves_no_copy_here(setup, database_url):  # last: it deletes the shared TICKET
    import psycopg
    processor, _, _, producer, _ = setup
    send(producer, "TicketPurged", {"number": 7, "at": now()})
    handle_next(processor)
    with psycopg.connect(database_url) as conn:
        left = conn.execute("select (select count(*) from ticket where ticket_id = %s) + "
                            "(select count(*) from message where ticket_id = %s)", (TICKET, TICKET)).fetchone()[0]
    assert left == 0

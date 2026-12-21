"""Dev: `uv run --env-file .env.dev python -m intelligence`."""

import logging
import signal

from . import telemetry
from .config import Settings
from .consumer import TicketEventProcessor, ensure_topics
from .db import migrate, open_pool
from .knowledge import KnowledgeClient, ServiceTokens
from .llm import FakeModel, OpenAiCompatibleModel


def main() -> None:
    telemetry.setup("intelligence")  # logging, tracing, metrics; before any connection opens
    s = Settings.from_env()
    migrate(s.database_url)
    ensure_topics(s.kafka_bootstrap)
    llm = OpenAiCompatibleModel(s.ai_api_key, s.ai_base_url, s.ai_model) if s.ai_api_key else FakeModel()
    logging.info("Model: %s", s.ai_model if s.ai_api_key else "fake (no SUPPORTFLOW_AI_API_KEY)")
    pool = open_pool(s.database_url)
    processor = TicketEventProcessor(s, pool, KnowledgeClient(s.knowledge_url, ServiceTokens(s.identity_url, s.client_id, s.client_secret)), llm)

    running = True

    def stop(*_):
        nonlocal running
        running = False
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)

    try:
        while running:
            processor.poll_once()
    finally:
        processor.close()
        pool.close()


if __name__ == "__main__":
    main()

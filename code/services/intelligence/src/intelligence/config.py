import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    database_url: str
    client_secret: str  # this service's OAuth2 client secret at Identity
    kafka_bootstrap: str = "localhost:9092"
    knowledge_url: str = "http://localhost:8001"
    identity_url: str = "http://localhost:8088"   # via the gateway
    client_id: str = "intelligence"
    ai_api_key: str | None = None  # unset = offline fake model
    ai_base_url: str = "https://api.groq.com/openai/v1"
    ai_model: str = "openai/gpt-oss-20b"
    # Passages less similar than this never reach the model. 0.65 from the retrieval eval (services/knowledge/eval,
    # 2026-12-10): keeps 13/13 right articles, lets 1/7 unanswerable questions through to the model.
    min_similarity: float = 0.65
    # Drafts only for fresh messages: on first start the service reads the whole topic to build its read model,
    # and drafting replies to months-old tickets would only burn tokens.
    max_age_minutes: int = 60

    @staticmethod
    def from_env() -> "Settings":
        e = os.environ
        return Settings(
            database_url=e["INTELLIGENCE_DATABASE_URL"],
            client_secret=e["INTELLIGENCE_CLIENT_SECRET"],
            kafka_bootstrap=e.get("SUPPORTFLOW_KAFKA_BOOTSTRAP_SERVERS", "localhost:9092"),
            knowledge_url=e.get("KNOWLEDGE_URL", "http://localhost:8001"),
            identity_url=e.get("SUPPORTFLOW_IDENTITY_URL", "http://localhost:8088"),
            client_id=e.get("INTELLIGENCE_CLIENT_ID", "intelligence"),
            ai_api_key=e.get("SUPPORTFLOW_AI_API_KEY") or None,
            ai_base_url=e.get("SUPPORTFLOW_AI_BASE_URL", "https://api.groq.com/openai/v1"),
            ai_model=e.get("SUPPORTFLOW_AI_MODEL", "openai/gpt-oss-20b"),
            min_similarity=float(e.get("INTELLIGENCE_MIN_SIMILARITY", "0.65")),
            max_age_minutes=int(e.get("INTELLIGENCE_MAX_AGE_MINUTES", "60")),
        )

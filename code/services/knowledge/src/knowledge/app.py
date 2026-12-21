"""HTTP API. Dev: `uv run --env-file .env.dev fastapi dev src/knowledge/app.py --port 8001`."""

import logging
import os
from collections.abc import Iterator
from contextlib import asynccontextmanager
from datetime import datetime
from typing import Annotated
from uuid import UUID

import jwt
from opentelemetry import trace
from opentelemetry.instrumentation.fastapi import FastAPIInstrumentor
from fastapi import Depends, FastAPI, HTTPException, Request, Response
from psycopg import Connection
from pydantic import BaseModel, ConfigDict, Field
from pydantic.alias_generators import to_camel

from . import store, telemetry
from .auth import Editor, Reader, Searcher, Staff
from .config import Settings
from .db import migrate, open_pool
from .embeddings import Embedder, FakeEmbedder, GeminiEmbedder
from .worker import EmbeddingWorker

log = logging.getLogger(__name__)


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)  # JSON in camelCase, like the Java API


class ArticleInput(ApiModel):
    title: str = Field(min_length=1, max_length=200)
    body: str = Field(min_length=1, max_length=100_000)


class Article(ApiModel):
    id: UUID
    title: str
    body: str
    created_at: datetime
    updated_at: datetime
    indexing: bool  # some chunks still wait for embeddings: search may miss them by meaning


class SearchRequest(ApiModel):
    query: str = Field(min_length=1, max_length=500)
    limit: int = Field(default=5, ge=1, le=20)


class SearchHit(ApiModel):
    article_id: UUID
    title: str
    heading: str | None
    content: str
    score: float  # fused rank score: only for ordering
    similarity: float | None  # cosine similarity 0..1 (meaning); None when only the words matched


def create_app(settings: Settings | None = None, embedder: Embedder | None = None,
               jwks: jwt.PyJWKClient | None = None) -> FastAPI:
    telemetry.setup("knowledge")  # logging, tracing, metrics; before the pool opens (lifespan)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        s = app.state.settings = settings or Settings.from_env()
        migrate(s.database_url)
        app.state.pool = open_pool(s.database_url)
        # Caches the keys for 5 minutes; refetches early when a token names a key it doesn't know.
        app.state.jwks = jwks or jwt.PyJWKClient(s.jwks_url, lifespan=300)
        app.state.embedder = embedder or (GeminiEmbedder(s.gemini_api_key) if s.gemini_api_key else FakeEmbedder())
        log.info("Embeddings: %s", type(app.state.embedder).__name__)
        app.state.worker = EmbeddingWorker(app.state.pool, app.state.embedder)
        if s.embed_poll_seconds > 0:
            app.state.worker.start(s.embed_poll_seconds)
        yield
        app.state.worker.stop()
        app.state.pool.close()

    # Browsable API docs for development. Production turns them off (KNOWLEDGE_API_DOCS=false): /api is public there.
    # The frontend's spec doesn't need them: `python -m knowledge.openapi` builds it in-process.
    docs = os.environ.get("KNOWLEDGE_API_DOCS", "true") != "false"
    app = FastAPI(title="SupportFlow Knowledge", lifespan=lifespan,
                  openapi_url="/api/knowledge/openapi.json" if docs else None,
                  docs_url="/api/knowledge/docs" if docs else None, redoc_url=None,
                  generate_unique_id_function=lambda route: route.name)  # operationId = function name → useListArticles
    # A span per request, continuing the caller's trace ("traceparent" from the gateway or AI Intelligence)
    FastAPIInstrumentor.instrument_app(app, excluded_urls="health")

    @app.middleware("http")
    async def request_id(request: Request, call_next):
        """X-Request-Id = the trace id, as in the Java services: quote it to find the request in Grafana."""
        response = await call_next(request)
        span = trace.get_current_span().get_span_context()
        if span.is_valid:
            response.headers["X-Request-Id"] = format(span.trace_id, "032x")
        return response

    def db(request: Request) -> Iterator[Connection]:
        with request.app.state.pool.connection() as conn:  # commits on success, rolls back on error
            yield conn

    # scope="function": commit before the response is sent, so a failed commit is never reported as success.
    Db = Annotated[Connection, Depends(db, scope="function")]

    @app.get("/api/knowledge/health", include_in_schema=False)
    def health() -> dict:  # for the gateway's health check: is this instance up?
        return {"status": "UP"}

    @app.get("/api/knowledge/articles")
    def list_articles(user: Staff, conn: Db) -> list[Article]:
        return store.list_articles(conn, user.tenant_id)

    @app.post("/api/knowledge/articles", status_code=201)
    def create_article(body: ArticleInput, user: Editor, conn: Db) -> Article:
        return store.create_article(conn, user.tenant_id, user.id, body.title, body.body)

    @app.get("/api/knowledge/articles/{article_id}")
    def get_article(article_id: UUID, user: Reader, conn: Db) -> Article:
        return store.get_article(conn, user.tenant_id, article_id) or _not_found()

    @app.put("/api/knowledge/articles/{article_id}")
    def update_article(article_id: UUID, body: ArticleInput, user: Editor, conn: Db) -> Article:
        return store.update_article(conn, user.tenant_id, article_id, body.title, body.body) or _not_found()

    @app.delete("/api/knowledge/articles/{article_id}", status_code=204)
    def delete_article(article_id: UUID, user: Editor, conn: Db) -> Response:
        if not store.delete_article(conn, user.tenant_id, article_id):
            _not_found()
        return Response(status_code=204)

    @app.post("/api/knowledge/search")
    def search(body: SearchRequest, user: Searcher, conn: Db, request: Request) -> list[SearchHit]:
        [embedding] = request.app.state.embedder.embed([body.query], "RETRIEVAL_QUERY")
        return store.search(conn, user.tenant_id, body.query, embedding, body.limit)

    return app


def _not_found():
    raise HTTPException(404, "Article not found")


app = create_app()  # settings are read from the environment at startup, not at import

"""Background thread that embeds pending chunks in batches."""

import logging
import threading

from psycopg_pool import ConnectionPool

from . import store
from .embeddings import Embedder

log = logging.getLogger(__name__)
BATCH = 50  # Gemini accepts up to 100 texts per call


class EmbeddingWorker:
    def __init__(self, pool: ConnectionPool, embedder: Embedder):
        self._pool = pool
        self._embedder = embedder
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None

    def run_once(self) -> int:
        """Embeds one batch; returns how many chunks it handled. The claim commits first, so the slow
        Gemini call holds no transaction or row locks."""
        with self._pool.connection() as conn:
            batch = store.claim_pending(conn, BATCH)
        if not batch:
            return 0
        vectors = self._embedder.embed([row["text"] for row in batch], "RETRIEVAL_DOCUMENT")
        with self._pool.connection() as conn:
            store.save_embeddings(conn, [(row["id"], v) for row, v in zip(batch, vectors, strict=True)])
        return len(batch)

    def start(self, poll_seconds: float) -> None:
        def loop() -> None:
            while not self._stop.is_set():
                try:
                    handled = self.run_once()
                except Exception:
                    log.exception("Embedding batch failed; its chunks are retried after the claim expires")
                    handled = 0
                if not handled:
                    self._stop.wait(poll_seconds)

        self._thread = threading.Thread(target=loop, name="embedding-worker", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()
        if self._thread:
            self._thread.join(timeout=10)

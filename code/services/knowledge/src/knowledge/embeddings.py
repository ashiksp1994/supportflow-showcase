"""Text → 768-number vectors. Gemini in real use; a deterministic fake offline and in tests."""

import math
import re
import zlib
from typing import Literal, Protocol

from opentelemetry import trace

DIMENSIONS = 768  # fixed in the schema (vector(768)): changing it means re-embedding everything
Task = Literal["RETRIEVAL_DOCUMENT", "RETRIEVAL_QUERY"]
tracer = trace.get_tracer("knowledge")


class Embedder(Protocol):
    def embed(self, texts: list[str], task: Task) -> list[list[float]]: ...


class GeminiEmbedder:
    def __init__(self, api_key: str):
        from google import genai
        from google.genai import types
        self._client = genai.Client(api_key=api_key)
        self._types = types

    def embed(self, texts: list[str], task: Task) -> list[list[float]]:
        # The SDK sends with httpx2, which OpenTelemetry doesn't instrument: one span by hand, so the call shows up.
        with tracer.start_as_current_span("embeddings gemini-embedding-001", kind=trace.SpanKind.CLIENT, attributes={
                "gen_ai.operation.name": "embeddings", "gen_ai.request.model": "gemini-embedding-001",
                "supportflow.texts": len(texts), "supportflow.task": task}):
            result = self._client.models.embed_content(
                model="gemini-embedding-001",
                contents=texts,
                config=self._types.EmbedContentConfig(task_type=task, output_dimensionality=DIMENSIONS),
            )
        # Only the full 3072-dim output comes normalised; a shortened one must be scaled back to length 1.
        return [_normalise(e.values) for e in result.embeddings]


class FakeEmbedder:
    """Bag of words hashed into buckets: shared words → similar vectors. No understanding of meaning."""

    def embed(self, texts: list[str], task: Task) -> list[list[float]]:
        vectors = []
        for text in texts:
            v = [0.0] * DIMENSIONS
            for word in re.findall(r"\w+", text.lower()):
                v[zlib.crc32(word.encode()) % DIMENSIONS] += 1.0
            vectors.append(_normalise(v))
        return vectors


def _normalise(v: list[float]) -> list[float]:
    length = math.hypot(*v)
    return [x / length for x in v] if length else v

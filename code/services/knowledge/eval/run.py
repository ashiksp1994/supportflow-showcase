"""Retrieval eval against the dev database and real Gemini embeddings. Writes into a throwaway tenant, then deletes it.

    cd services/knowledge
    SUPPORTFLOW_GEMINI_API_KEY=$(cat ~/.config/supportflow/gemini-key) uv run --env-file .env.dev python eval/run.py
"""

import os
import tomllib
import uuid
from pathlib import Path

from knowledge import store
from knowledge.db import migrate, open_pool
from knowledge.embeddings import GeminiEmbedder
from knowledge.worker import EmbeddingWorker

data = tomllib.loads((Path(__file__).parent / "retrieval.toml").read_text())
url = os.environ["KNOWLEDGE_DATABASE_URL"]
embedder = GeminiEmbedder(os.environ["SUPPORTFLOW_GEMINI_API_KEY"])
tenant, author = uuid.uuid4(), uuid.uuid4()
migrate(url)
pool = open_pool(url)
try:
    with pool.connection() as conn:
        titles = {store.create_article(conn, tenant, author, a["title"], a["body"])["id"]: a["title"] for a in data["article"]}
    worker = EmbeddingWorker(pool, embedder)
    while worker.run_once():
        pass

    questions = data["question"]
    vectors = embedder.embed([q["q"] for q in questions], "RETRIEVAL_QUERY")
    results = []  # (expected title, [(title, similarity)] in rank order)
    with pool.connection() as conn:
        for q, v in zip(questions, vectors):
            hits = store.search(conn, tenant, q["q"], v, 5)
            results.append((q["expect"], [(titles[h["article_id"]], h["similarity"] or 0.0) for h in hits]))
finally:
    with pool.connection() as conn:
        conn.execute("delete from article where tenant_id = %s", (tenant,))
    pool.close()

answerable = [r for r in results if r[0]]
unanswerable = [r for r in results if not r[0]]
hit1 = sum(hits[0][0] == exp for exp, hits in answerable)
hit3 = sum(exp in [t for t, _ in hits[:3]] for exp, hits in answerable)
print(f"{len(answerable)} answerable: right article first {hit1}, in top 3 {hit3}")
for exp, hits in results:
    best = max((s for t, s in hits if t == exp), default=None)
    print(f"  {exp or '(none)':28} right={best and round(best, 3)!s:6} best other={max((s for t, s in hits if t != exp), default=0):.3f}")

print("\ncutoff  answer kept  wrong passages kept  unanswerable with a passage (would draft)")
for cutoff in [0.55, 0.6, 0.625, 0.65, 0.675, 0.7, 0.725, 0.75]:
    kept = sum(any(t == exp and s >= cutoff for t, s in hits) for exp, hits in answerable)
    wrong = sum(sum(t != exp and s >= cutoff for t, s in hits) for exp, hits in results)
    leaks = sum(any(s >= cutoff for _, s in hits) for _, hits in unanswerable)
    print(f"{cutoff:6.3f}  {kept:3}/{len(answerable):<8} {wrong:3}                  {leaks}/{len(unanswerable)}")

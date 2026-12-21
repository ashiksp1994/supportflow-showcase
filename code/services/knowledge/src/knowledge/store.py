"""All SQL. Every function that reads or writes tenant data takes tenant_id and filters on it:
there is no Hibernate @TenantId here, so this module is the one place isolation is enforced."""

from uuid import UUID, uuid4

from pgvector import Vector
from psycopg import Connection

from .chunking import chunk

_ARTICLE = """
    a.id, a.title, a.body, a.created_at, a.updated_at,
    exists (select 1 from chunk c where c.article_id = a.id and c.embedding is null) as indexing
"""


def list_articles(conn: Connection, tenant: UUID) -> list[dict]:
    return conn.execute(f"select {_ARTICLE} from article a where a.tenant_id = %s order by a.updated_at desc",
                        (tenant,)).fetchall()


def get_article(conn: Connection, tenant: UUID, article_id: UUID) -> dict | None:
    return conn.execute(f"select {_ARTICLE} from article a where a.tenant_id = %s and a.id = %s",
                        (tenant, article_id)).fetchone()


def create_article(conn: Connection, tenant: UUID, author: UUID, title: str, body: str) -> dict:
    article_id = uuid4()
    conn.execute("insert into article (id, tenant_id, title, body, created_by) values (%s, %s, %s, %s, %s)",
                 (article_id, tenant, title, body, author))
    _replace_chunks(conn, tenant, article_id, body)
    return get_article(conn, tenant, article_id)


def update_article(conn: Connection, tenant: UUID, article_id: UUID, title: str, body: str) -> dict | None:
    updated = conn.execute("update article set title = %s, body = %s, updated_at = now() "
                           "where tenant_id = %s and id = %s", (title, body, tenant, article_id)).rowcount
    if not updated:
        return None
    _replace_chunks(conn, tenant, article_id, body)
    return get_article(conn, tenant, article_id)


def delete_article(conn: Connection, tenant: UUID, article_id: UUID) -> bool:
    return conn.execute("delete from article where tenant_id = %s and id = %s", (tenant, article_id)).rowcount > 0


def _replace_chunks(conn: Connection, tenant: UUID, article_id: UUID, body: str) -> None:
    # New chunks start without an embedding; the worker picks them up. Saving never waits on Gemini.
    conn.execute("delete from chunk where article_id = %s", (article_id,))
    with conn.cursor() as cur:
        cur.executemany(
            "insert into chunk (article_id, tenant_id, position, heading, content) values (%s, %s, %s, %s, %s)",
            [(article_id, tenant, i, c.heading, c.content) for i, c in enumerate(chunk(body))])


def claim_pending(conn: Connection, limit: int) -> list[dict]:
    """Same claim pattern as the SLA scanner: SKIP LOCKED lets several workers share the queue.
    A claim older than 5 minutes counts as abandoned (worker crashed or Gemini failed) and is retried."""
    return conn.execute("""
        update chunk c set claimed_at = now()
        from article a
        where a.id = c.article_id and c.id in (
            select id from chunk
            where embedding is null and (claimed_at is null or claimed_at < now() - interval '5 minutes')
            order by id limit %s
            for update skip locked)
        returning c.id, concat_ws(E'\\n', a.title, c.heading, c.content) as text
    """, (limit,)).fetchall()


def save_embeddings(conn: Connection, embeddings: list[tuple[int, list[float]]]) -> None:
    with conn.cursor() as cur:
        cur.executemany("update chunk set embedding = %s where id = %s",
                        [(Vector(v), chunk_id) for chunk_id, v in embeddings])


def search(conn: Connection, tenant: UUID, query: str, query_embedding: list[float], limit: int) -> list[dict]:
    """Hybrid search: top 20 by meaning (pgvector) + top 20 by words (full-text), merged with
    reciprocal rank fusion: score = Σ 1/(60 + rank). Uses only ranks, so the two score scales never mix."""
    # The tenant filter runs after the HNSW index has picked its candidates; iterative scan keeps
    # fetching more until 20 rows survive the filter (pgvector 0.8), instead of returning too few.
    conn.execute("set local hnsw.iterative_scan = relaxed_order")
    return conn.execute("""
        with semantic as (
            select id, distance, row_number() over (order by distance) as rank from (
                select c.id, c.embedding <=> %(embedding)s as distance
                from chunk c
                where c.tenant_id = %(tenant)s and c.embedding is not null
                order by distance limit 20) s),
        keyword as (
            select id, row_number() over (order by score desc) as rank from (
                select c.id, ts_rank_cd(c.tsv, q) as score
                from chunk c, websearch_to_tsquery('english', %(query)s) q
                where c.tenant_id = %(tenant)s and c.tsv @@ q
                order by score desc limit 20) k),
        fused as (
            select id, sum(1.0 / (60 + rank)) as score
            from (select id, rank from semantic union all select id, rank from keyword) both_lists
            group by id)
        select c.article_id, a.title, c.heading, c.content, f.score::float as score,
               (1 - s.distance)::float as similarity  -- cosine similarity; null for keyword-only hits
        from fused f
        join chunk c on c.id = f.id
        left join semantic s on s.id = f.id
        join article a on a.id = c.article_id
        order by f.score desc
        limit %(limit)s
    """, {"tenant": tenant, "query": query, "embedding": Vector(query_embedding), "limit": limit}).fetchall()

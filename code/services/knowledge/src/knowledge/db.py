"""Connection pool and a minimal Flyway-style migration runner (numbered .sql files, applied once, in order)."""

from importlib.resources import files

import psycopg
from pgvector.psycopg import register_vector
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool

MIGRATIONS_LOCK = 7_420_001  # any constant; pg_advisory_lock serialises replicas starting together


def migrate(url: str) -> None:
    with psycopg.connect(url, autocommit=True) as conn:
        conn.execute("select pg_advisory_lock(%s)", (MIGRATIONS_LOCK,))
        conn.execute(
            "create table if not exists schema_version (version text primary key, applied_at timestamptz not null default now())"
        )
        done = {row[0] for row in conn.execute("select version from schema_version")}
        scripts = sorted((f for f in files("knowledge").joinpath("migrations").iterdir() if f.name.endswith(".sql")),
                         key=lambda f: f.name)
        for script in scripts:
            if script.name not in done:
                with conn.transaction():
                    conn.execute(script.read_text())
                    conn.execute("insert into schema_version (version) values (%s)", (script.name,))
        conn.execute("select pg_advisory_unlock(%s)", (MIGRATIONS_LOCK,))


def _configure(conn: psycopg.Connection) -> None:
    register_vector(conn)  # needs the extension, so the pool opens after migrate()
    conn.row_factory = dict_row


def open_pool(url: str) -> ConnectionPool:
    return ConnectionPool(url, min_size=1, max_size=5, configure=_configure, open=True)

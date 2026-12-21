# Build stage: uv installs exactly the locked dependencies into /app/.venv.
FROM docker.io/python:3.15-slim AS build
COPY --from=ghcr.io/astral-sh/uv:0.13.10 /uv /bin/uv
ENV UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_PYTHON_DOWNLOADS=0
WORKDIR /app
# Dependencies first: this layer is reused until uv.lock changes, so code edits rebuild in seconds.
COPY pyproject.toml uv.lock .python-version ./
RUN uv sync --frozen --no-dev --no-install-project
COPY src ./src
RUN uv sync --frozen --no-dev --no-editable

# Run stage: same Python, just the virtualenv. No uv, no build tools, not root.
FROM docker.io/python:3.15-slim
RUN useradd --system --uid 10001 app
COPY --from=build --chown=app /app/.venv /app/.venv
ENV PATH=/app/.venv/bin:$PATH PYTHONUNBUFFERED=1
USER app
EXPOSE 8001
# Exec form: Python is PID 1 and gets SIGTERM itself on "compose stop" (no shell in between to swallow it).
CMD ["uvicorn", "knowledge.app:app", "--host", "0.0.0.0", "--port", "8001"]

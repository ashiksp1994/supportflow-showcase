"""Client for the Knowledge Service's search API (synchronous HTTP: the draft can't be written without the answer).

Authenticates as a service: OAuth2 client credentials at Identity give a short-lived token with role SERVICE and
no tenant; each search names its tenant in X-Tenant-Id."""

import threading
import time
from uuid import UUID

import httpx


class ServiceTokens:
    """Fetches a token once and reuses it until shortly before it expires (one call per ~5 minutes, not per search)."""

    def __init__(self, identity_url: str, client_id: str, client_secret: str, transport: httpx.BaseTransport | None = None):
        self._http = httpx.Client(base_url=identity_url, timeout=10, transport=transport)
        self._form = {"grant_type": "client_credentials", "client_id": client_id, "client_secret": client_secret}
        self._lock = threading.Lock()
        self._token: str | None = None
        self._expires_at = 0.0

    def get(self) -> str:
        with self._lock:
            if self._token is None or time.monotonic() > self._expires_at - 30:
                r = self._http.post("/api/auth/service-token", data=self._form)
                r.raise_for_status()
                body = r.json()
                self._token, self._expires_at = body["access_token"], time.monotonic() + body["expires_in"]
            return self._token

    def forget(self) -> None:
        with self._lock:
            self._token = None


class KnowledgeClient:
    def __init__(self, base_url: str, tokens: ServiceTokens, transport: httpx.BaseTransport | None = None):
        self._http = httpx.Client(base_url=base_url, timeout=15, transport=transport)
        self._tokens = tokens

    def search(self, tenant_id: UUID, query: str, limit: int) -> list[dict]:
        r = self._post(tenant_id, query, limit)
        if r.status_code == 401:  # e.g. Identity restarted with a new key: get a fresh token once
            self._tokens.forget()
            r = self._post(tenant_id, query, limit)
        r.raise_for_status()
        return r.json()

    def _post(self, tenant_id: UUID, query: str, limit: int) -> httpx.Response:
        return self._http.post("/api/knowledge/search", json={"query": query, "limit": limit},
                               headers={"Authorization": "Bearer " + self._tokens.get(), "X-Tenant-Id": str(tenant_id)})

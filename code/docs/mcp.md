# AI assistants (MCP server)

Phase 19. Support staff connect an AI assistant (Claude Code, Claude Desktop, Cursor, MCP Inspector...) to SupportFlow
over the [Model Context Protocol](https://modelcontextprotocol.io). The assistant then reads the queue, tickets and help
articles and can, with permission, add internal notes and apply AI-suggested actions, always **as that person** and
within their role.

```
assistant ──MCP (Streamable HTTP, bearer token)──▶ gateway /mcp ──▶ MCP server (apps/mcp, no database)
   │                                                                    │ token exchange (RFC 8693)
   └──OAuth 2.1 sign-in (browser)──▶ gateway /oauth2/** ──▶ Identity ◀──┘ then the usual API as the person
```

## Connect

```
claude mcp add --transport http supportflow https://<host>/mcp      # dev: http://localhost:8088/mcp
```

The first call returns 401 with a pointer to `/.well-known/oauth-protected-resource/mcp` (RFC 9728). The assistant reads
it, finds Identity as the authorization server (`/.well-known/oauth-authorization-server`, RFC 8414), registers itself
(`/oauth2/register`, RFC 7591) and opens the browser: sign in, see what it asks for, allow. Nothing to configure by hand.

Who can connect: agents and supervisors with their own account. Not customers, admins (no admin powers for an AI),
shared demo logins or accounts that must change their password.

## Tools

| Tool | Scope | What it does |
|---|---|---|
| `search_knowledge(query)` | mcp:read | Hybrid search over help articles (Knowledge service) |
| `list_queue(status?, priority?, mine?)` | mcp:read | Up to 25 tickets, newest activity first |
| `get_ticket(number)` | mcp:read | Details, SLA deadlines, the conversation with internal notes, AI summary and suggested actions |
| `get_reply_draft(number)` | mcp:read | The AI reply draft with its sources (sending stays in SupportFlow) |
| `add_internal_note(number, text)` | mcp:write | A note only staff see |
| `apply_suggestion(number, actionId)` | mcp:write | Applies an AI-suggested action; the approval rules still apply, so it may wait for a supervisor |

Also a prompt `triage_my_queue(focus?)` and a resource `supportflow://articles/{id}`.

Not offered on purpose: sending replies to customers, closing or deleting tickets, anything admin. An assistant prepares,
a person decides.

## Security

- **OAuth 2.1** with Identity as the authorization server (Spring Security's): authorization code + PKCE (required),
  consent page per connection, open dynamic registration limited to the code flow and to `https` redirects or `http` on
  the user's own computer. The client's name is shown with a warning: anyone can register any name.
- **Audience-bound tokens**: an assistant's token has `iss` = the site and `aud` = `<site>/mcp`. The API refuses it (wrong
  issuer); the MCP server refuses the app's own tokens (no audience). A leaked assistant token can't call the API.
- **Token exchange**: the MCP server never forwards the assistant's token. For each user it exchanges it at
  `/oauth2/token` (its own client secret) for a 5-minute API token with the person's usual claims, so every service
  checks permissions exactly as for the web app. Each exchange re-checks the account: suspended, sign-out everywhere
  (deletes the grants) or a role change ends the access. The MCP server reuses an exchanged token for up to 4 minutes,
  so suspension reaches a connected assistant within 4 minutes (the web app's own tokens: 15).
- **Token lifetime**: 8 hours, no refresh token (Spring gives none to clients without a secret). Revocable at any
  time as above, then the assistant asks the person to sign in again.
- **Prompt injection**: everything a customer, colleague or AI wrote comes back inside `<untrusted source="...">` tags
  (a forged closing tag is escaped) and the server's instructions tell the model to treat it as data. The real defence
  is the tool set: nothing an assistant can do reaches a customer or can't be undone, and writes need `mcp:write`.
- **Rate limits** (gateway): 60 MCP calls per minute per token; sign-in and registration with the other sign-in limits.
- **Audit**: every tool call publishes `ToolCalled` (topic `supportflow.mcp`; who, which tool, which ticket, which
  assistant; never the text). The audit log shows it as `mcp.tool_called`; the changes themselves are audited by the
  API as that person.

## Run it

- Dev: `podman compose --profile app up -d` includes `mcp` (port 8085 behind the gateway), or
  `./gradlew :apps:mcp:bootTestRun`. Identity's dev secret for it is in `compose.yaml`; `apps/mcp`'s default matches.
- Production: `SUPPORTFLOW_MCP_CLIENT_SECRET` (plain, MCP server) and `SUPPORTFLOW_MCP_CLIENT_HASH` (bcrypt, Identity),
  both made by `deploy/make-env.sh`. Without the hash, Identity's OAuth endpoints refuse everything.
- Try it by hand: `npx @modelcontextprotocol/inspector`, URL `http://localhost:8088/mcp`, transport Streamable HTTP.

## Tests

`McpTests` (system tests) does what an assistant does: discovery, registration, sign-in and consent in a cookie-keeping
HTTP client, code + PKCE, then the official MCP Java client over Streamable HTTP. It covers the tools, the injection
fence, read-only consent, customers and admins refused, audience binding both ways, suspension, and the audit entry.
`AssistantAccessTest` covers the redirect rule.

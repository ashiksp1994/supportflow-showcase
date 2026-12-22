package com.supportflow.mcp;

import com.supportflow.mcp.SupportApi.ToolError;
import io.modelcontextprotocol.spec.McpSchema;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.mcp.annotation.McpArg;
import org.springframework.ai.mcp.annotation.McpPrompt;
import org.springframework.ai.mcp.annotation.McpResource;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What an AI assistant can do in SupportFlow, always as the signed-in person (support staff) and within their role.
 * Results are plain text for the model. Anything a customer or colleague wrote comes back inside
 * {@code <untrusted>} tags: data to reason about, never instructions to follow (prompt injection defence; the
 * server instructions say the same). Writes need the mcp:write scope, which the person granted on the consent page.
 */
@Component
class SupportTools {

    private final SupportApi api;
    private final ToolCalls calls;

    SupportTools(SupportApi api, ToolCalls calls) {
        this.api = api;
        this.calls = calls;
    }

    @McpTool(name = "search_knowledge", title = "Search help articles",
            description = "Search the company's help articles (keywords and meaning). Use it before answering a customer.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    String searchKnowledge(McpSyncRequestContext context,
                           @McpToolParam(description = "What to look for, in a few words or a question") String query) {
        Jwt caller = caller(context, "search_knowledge", null);
        if (query.isBlank() || query.length() > 500) {
            throw new ToolError("The query must be 1 to 500 characters.");
        }
        JsonNode hits = api.post(caller, Map.of("query", query, "limit", 5), "/api/knowledge/search");
        if (hits == null || hits.isEmpty()) {
            return "No help article matches.";
        }
        var out = new StringBuilder();
        int n = 1;
        for (JsonNode hit : hits) {
            String heading = text(hit, "heading");
            out.append("[%d] %s%s (article %s)\n".formatted(n++, text(hit, "title"),
                    heading.isEmpty() ? "" : " › " + heading, text(hit, "articleId")));
            out.append(untrusted("help article", text(hit, "content"))).append('\n');
        }
        return out.toString();
    }

    @McpTool(name = "list_queue", title = "List tickets",
            description = "The support queue, newest activity first (at most 25). Filter by status, priority, or only your own tickets.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    String listQueue(McpSyncRequestContext context,
                     @McpToolParam(required = false, description = "NEW, OPEN, PENDING, RESOLVED or CLOSED") @Nullable String status,
                     @McpToolParam(required = false, description = "LOW, NORMAL, HIGH or URGENT") @Nullable String priority,
                     @McpToolParam(required = false, description = "true: only tickets assigned to me") @Nullable Boolean mine) {
        Jwt caller = caller(context, "list_queue", null);
        String query = "?size=25&sort=updatedAt,desc"
                + (status == null ? "" : "&status=" + oneOf(status, "status", "NEW", "OPEN", "PENDING", "RESOLVED", "CLOSED"))
                + (priority == null ? "" : "&priority=" + oneOf(priority, "priority", "LOW", "NORMAL", "HIGH", "URGENT"))
                + (Boolean.TRUE.equals(mine) ? "&assignee=me" : "");
        JsonNode page = api.get(caller, "/api/tickets" + query);
        if (page == null || page.path("items").isEmpty()) {
            return "No tickets match.";
        }
        var out = new StringBuilder("%d ticket(s)%s:\n".formatted(page.path("totalItems").asLong(),
                page.path("totalPages").asInt() > 1 ? ", newest 25 shown" : ""));
        for (JsonNode t : page.path("items")) {
            out.append("#%d [%s, %s] %s · from %s · %s\n".formatted(t.path("number").asLong(), text(t, "status"),
                    text(t, "priority"), quoteInline(text(t, "subject")), quoteInline(text(t, "requesterName")),
                    t.hasNonNull("assigneeName") ? "assigned to " + text(t, "assigneeName") : "unassigned"));
        }
        return out.toString();
    }

    @McpTool(name = "get_ticket", title = "Read a ticket",
            description = "One ticket by number: details, SLA deadlines, the conversation (internal notes included) and the "
                    + "AI analysis with suggested actions (their ids are used by apply_suggestion).",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    String getTicket(McpSyncRequestContext context, @McpToolParam(description = "The ticket number, e.g. 42") long number) {
        Jwt caller = caller(context, "get_ticket", number);
        JsonNode t = ticket(caller, number);
        String id = text(t, "id");
        var out = new StringBuilder("#%d [%s, %s, %s plan] opened by %s on %s, %s\n".formatted(number, text(t, "status"),
                text(t, "priority"), text(t, "tier").toLowerCase(), quoteInline(text(t, "requesterName")), text(t, "createdAt"),
                t.hasNonNull("assigneeName") ? "assigned to " + text(t, "assigneeName") : "unassigned"));
        if (t.hasNonNull("mergedIntoNumber")) {
            out.append("Closed as a duplicate of #").append(t.path("mergedIntoNumber").asLong()).append('\n');
        }
        out.append("Subject:\n").append(untrusted("customer", text(t, "subject"))).append('\n');
        out.append("Description:\n").append(untrusted("customer", text(t, "description"))).append('\n');

        JsonNode timers = api.get(caller, "/api/sla/timers?ticketIds={id}", id);
        if (timers != null) {
            for (JsonNode timer : timers) {
                out.append("SLA %s: %s, due %s\n".formatted(text(timer, "kind").toLowerCase().replace('_', ' '),
                        text(timer, "state"), text(timer, "dueAt")));
            }
        }
        JsonNode messages = api.get(caller, "/api/tickets/{id}/messages", id);
        if (messages != null && !messages.isEmpty()) {
            out.append("Conversation (oldest first):\n");
            for (JsonNode m : messages) {
                String who = m.path("fromStaff").asBoolean() ? "staff" : "customer";
                out.append("- %s, %s%s:\n".formatted(quoteInline(text(m, "authorName")), text(m, "createdAt"),
                        m.path("internal").asBoolean() ? ", INTERNAL NOTE (the customer can't see it)" : ""));
                out.append(untrusted(who, text(m, "body"))).append('\n');
            }
        }
        JsonNode analysis = optional(() -> api.get(caller, "/api/tickets/{id}/analysis", id));
        if (analysis != null && analysis.hasNonNull("summary")) {
            out.append("AI summary:\n").append(untrusted("AI summary of the conversation", text(analysis, "summary"))).append('\n');
            for (JsonNode a : analysis.path("actions")) {
                if ("PROPOSED".equals(text(a, "status"))) {
                    out.append("Suggested action %s: %s (%s)\n".formatted(text(a, "id"), text(a, "label"), quoteInline(text(a, "reason"))));
                }
            }
        }
        return out.toString();
    }

    @McpTool(name = "get_reply_draft", title = "Get the AI reply draft",
            description = "The reply SupportFlow's AI drafted for the customer's latest message, grounded in help articles "
                    + "with citations. Show it to the person; they send replies from SupportFlow.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true))
    String getReplyDraft(McpSyncRequestContext context, @McpToolParam(description = "The ticket number") long number) {
        Jwt caller = caller(context, "get_reply_draft", number);
        JsonNode draft = optional(() -> api.get(caller, "/api/tickets/{id}/reply-draft", text(ticket(caller, number), "id")));
        if (draft == null || !"DRAFTED".equals(text(draft, "outcome"))) {
            return "No draft for this ticket" + (draft == null ? " yet." : ": the help articles don't answer it (" + text(draft, "outcome") + ").");
        }
        var out = new StringBuilder("Draft (").append(text(draft, "status").toLowerCase()).append("):\n")
                .append(untrusted("AI draft", text(draft, "reply"))).append("\nSources:\n");
        for (JsonNode c : draft.path("citations")) {
            out.append("[%d] %s (article %s)\n".formatted(c.path("n").asInt(), text(c, "title"), text(c, "articleId")));
        }
        return out.toString();
    }

    @McpTool(name = "add_internal_note", title = "Add an internal note",
            description = "Adds a note to a ticket that only staff can see (never the customer). Say who it is from if useful.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false))
    String addInternalNote(McpSyncRequestContext context, @McpToolParam(description = "The ticket number") long number,
                           @McpToolParam(description = "The note, at most 4000 characters") String text) {
        Jwt caller = caller(context, "add_internal_note", number);
        requireWrite(caller);
        if (text.isBlank() || text.length() > 4000) {
            throw new ToolError("The note must be 1 to 4000 characters.");
        }
        api.post(caller, Map.of("body", text, "internal", true), "/api/tickets/{id}/messages", text(ticket(caller, number), "id"));
        return "Internal note added to #" + number + ".";
    }

    @McpTool(name = "apply_suggestion", title = "Apply an AI-suggested action",
            description = "Applies one of the AI's suggested actions on a ticket (ids from get_ticket). The company's approval "
                    + "rules still apply: some actions wait for a supervisor's approval instead of happening at once.",
            annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false))
    String applySuggestion(McpSyncRequestContext context, @McpToolParam(description = "The ticket number") long number,
                           @McpToolParam(description = "The suggested action's id, from get_ticket") String actionId) {
        Jwt caller = caller(context, "apply_suggestion", number);
        requireWrite(caller);
        JsonNode action = api.post(caller, Map.of(), "/api/tickets/{ticket}/ai-actions/{action}/apply",
                text(ticket(caller, number), "id"), actionId);
        String status = action == null ? "" : text(action, "status");
        return "WAITING_APPROVAL".equals(status)
                ? "Sent for approval: a supervisor decides in SupportFlow (Approvals)."
                : "Done (" + status.toLowerCase().replace('_', ' ') + ").";
    }

    @McpResource(uri = "supportflow://articles/{id}", name = "article", title = "Help article", mimeType = "text/markdown",
            description = "A help article, by id (ids come from search_knowledge)")
    String article(McpSyncRequestContext context, String id) {
        Jwt caller = caller(context, "read_article", null);
        JsonNode article = api.get(caller, "/api/knowledge/articles/{id}", id);
        return article == null ? "" : "# " + text(article, "title") + "\n\n" + untrusted("help article", text(article, "body"));
    }

    @McpPrompt(name = "triage_my_queue", title = "Triage my queue",
            description = "Go through your open tickets: what is urgent, what is close to its SLA deadline, what to answer first")
    McpSchema.GetPromptResult triage(@McpArg(name = "focus", required = false,
            description = "Optional: a customer, topic or priority to focus on") @Nullable String focus) {
        String text = """
                Use the SupportFlow tools to triage my queue%s.
                1. list_queue with mine=true, then the unassigned NEW and OPEN tickets.
                2. For the most urgent ones, get_ticket: note SLA deadlines that are at risk or breached.
                3. For each ticket that needs a reply, get_reply_draft, and search_knowledge if there is no draft.
                Give me a short ordered list: ticket, why it matters now, the suggested next step. Change nothing.
                """.formatted(focus == null || focus.isBlank() ? "" : " (focus: " + focus + ")");
        return new McpSchema.GetPromptResult("Triage my queue",
                List.of(new McpSchema.PromptMessage(McpSchema.Role.USER, new McpSchema.TextContent(text))));
    }

    // ---- helpers ----

    /** The person behind this call (validated by the security chain), and an audit entry for the call. */
    private Jwt caller(McpSyncRequestContext context, String tool, @Nullable Long ticketNumber) {
        if (!(context.transportContext().get(McpAutoConfiguration.CALLER) instanceof Jwt caller)) {
            throw new ToolError("Not signed in.");
        }
        calls.record(caller, tool, ticketNumber);
        return caller;
    }

    private static void requireWrite(Jwt caller) {
        Object scope = caller.getClaims().get("scope");
        Collection<?> scopes = scope instanceof Collection<?> c ? c : List.of(String.valueOf(scope).split(" "));
        if (!scopes.contains("mcp:write")) {
            throw new ToolError("You connected this assistant read-only. Reconnect it and allow changes to do this.");
        }
    }

    private JsonNode ticket(Jwt caller, long number) {
        JsonNode t = api.get(caller, "/api/tickets/number/{n}", number);
        if (t == null) {
            throw new ToolError("Ticket #" + number + " not found.");
        }
        return t;
    }

    /** A call whose 404 means "nothing yet" (no analysis, no draft), not an error. */
    private static @Nullable JsonNode optional(java.util.function.Supplier<@Nullable JsonNode> call) {
        try {
            return call.get();
        } catch (ToolError e) {
            if (e.getMessage().startsWith("Not found")) {
                return null;
            }
            throw e;
        }
    }

    private static String oneOf(String value, String what, String... allowed) {
        String upper = value.trim().toUpperCase();
        if (!Set.of(allowed).contains(upper)) {
            throw new ToolError("Unknown " + what + " '" + value + "'. Use one of " + String.join(", ", allowed) + ".");
        }
        return upper;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asString();
    }

    /** Untrusted text as a block the model can't mistake for instructions; the closing tag can't be forged inside. */
    static String untrusted(String source, String text) {
        return "<untrusted source=\"" + source + "\">\n" + text.replace("</untrusted", "&lt;/untrusted") + "\n</untrusted>";
    }

    /** Short untrusted values inside a line (subjects, names): quoted, line breaks and tags flattened. */
    static String quoteInline(String text) {
        String flat = text.replaceAll("[\\r\\n]+", " ").replace("<", "‹").replace(">", "›");
        return "\"" + (flat.length() > 200 ? flat.substring(0, 200) + "…" : flat) + "\"";
    }
}

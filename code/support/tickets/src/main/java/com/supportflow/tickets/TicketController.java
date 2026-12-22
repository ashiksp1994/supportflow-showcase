package com.supportflow.tickets;

import org.springframework.security.access.prepost.PreAuthorize;
import com.supportflow.web.CurrentUser;
import com.supportflow.tickets.TicketViews.TicketDetail;
import com.supportflow.tickets.TicketViews.TicketFilter;
import com.supportflow.tickets.TicketViews.TicketSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Thin HTTP layer: validate input, pass the caller on, return views. Rules live in TicketService. */
@RestController
@PreAuthorize("hasAnyRole('CUSTOMER', 'AGENT', 'SUPERVISOR', 'TENANT_ADMIN')") // the help desk; setup admins don't take part
@RequestMapping("/api/tickets")
class TicketController {

    record CreateTicketRequest(@NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 20000) String description) {
    }

    record ChangeStatusRequest(@NotNull TicketStatus status) {
    }

    record ChangePriorityRequest(@NotNull TicketPriority priority) {
    }

    record RateRequest(@Min(1) @Max(5) int rating, @Nullable @Size(max = 1000) String comment) {
    }

    record AssignRequest(@Nullable UUID assigneeId) {
    }

    record MergeRequest(@Min(1) long intoNumber) {
    }

    /** One page of the queue. Our own record (not Spring's Page) keeps the JSON small and stable. */
    record TicketPage(List<TicketSummary> items, int page, int size, long totalItems, int totalPages) {
        static TicketPage of(Page<TicketSummary> page) {
            return new TicketPage(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
        }
    }

    private final TicketService tickets;

    TicketController(TicketService tickets) {
        this.tickets = tickets;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TicketDetail createTicket(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody CreateTicketRequest req) {
        return tickets.create(user, req.subject(), req.description());
    }

    /** Queue (staff) or "my tickets" (customers). ?status=OPEN&priority=HIGH&assignee=me|unassigned|{id}&page=0&size=25 */
    @GetMapping
    TicketPage listTickets(@AuthenticationPrincipal CurrentUser user,
                           @RequestParam(required = false) @Nullable TicketStatus status,
                           @RequestParam(required = false) @Nullable TicketPriority priority,
                           @RequestParam(required = false) @Nullable String assignee,
                           @PageableDefault(size = 25, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return TicketPage.of(tickets.list(user, new TicketFilter(status, priority, assignee), pageable));
    }

    @GetMapping("/{id}")
    TicketDetail getTicket(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id) {
        return tickets.get(user, id);
    }

    @GetMapping("/number/{number}")
    TicketDetail getTicketByNumber(@AuthenticationPrincipal CurrentUser user, @PathVariable long number) {
        return tickets.getByNumber(user, number);
    }

    @PutMapping("/{id}/status")
    TicketDetail changeStatus(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                              @Valid @RequestBody ChangeStatusRequest req) {
        return tickets.changeStatus(user, id, req.status());
    }

    @PutMapping("/{id}/priority")
    TicketDetail changePriority(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                                @Valid @RequestBody ChangePriorityRequest req) {
        return tickets.changePriority(user, id, req.priority());
    }

    @PutMapping("/{id}/rating")
    TicketDetail rateTicket(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @Valid @RequestBody RateRequest req) {
        return tickets.rate(user, id, req.rating(), req.comment());
    }

    /** TK-8: close this ticket as a duplicate of #intoNumber (same customer). */
    @PostMapping("/{id}/merge")
    TicketDetail mergeTicket(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id, @Valid @RequestBody MergeRequest req) {
        return tickets.merge(user, id, req.intoNumber());
    }

    @PutMapping("/{id}/assignee")
    TicketDetail assignTicket(@AuthenticationPrincipal CurrentUser user, @PathVariable UUID id,
                              @RequestBody AssignRequest req) {
        return tickets.assign(user, id, req.assigneeId());
    }
}

package com.supportflow.sla;

import com.supportflow.sla.SlaService.PolicyView;
import com.supportflow.sla.SlaTimer.TimerView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import com.supportflow.tickets.TicketPriority;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** SLA targets are internal: staff only. Customers never see the clocks. */
@RestController
@RequestMapping("/api/sla")
@PreAuthorize("hasAnyRole('AGENT', 'SUPERVISOR', 'TENANT_ADMIN')")
class SlaController {

    private static final int ONE_YEAR = 365 * 24 * 60;

    record PolicyUpdate(@NotNull TicketPriority priority,
                        @Min(1) @Max(ONE_YEAR) int firstResponseMinutes,
                        @Min(1) @Max(ONE_YEAR) int resolutionMinutes) {
    }

    private final SlaService sla;

    SlaController(SlaService sla) {
        this.sla = sla;
    }

    @GetMapping("/policies")
    List<PolicyView> listSlaPolicies() {
        return sla.policies();
    }

    @PutMapping("/policies")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    List<PolicyView> updateSlaPolicies(@RequestBody @Size(max = 4) List<@Valid PolicyUpdate> updates) {
        return sla.updatePolicies(updates.stream()
                .map(u -> new PolicyView(u.priority(), u.firstResponseMinutes(), u.resolutionMinutes())).toList());
    }

    /** SL-2: clocks for a page of tickets in one call (the queue passes the ids it is showing). */
    @GetMapping("/timers")
    List<TimerView> listSlaTimers(@RequestParam @Size(max = 100) List<UUID> ticketIds) {
        return sla.timers(ticketIds);
    }
}

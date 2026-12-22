package com.supportflow.sla;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalTime;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotBlank;
import com.supportflow.sla.SlaService.ScheduleView;
import com.supportflow.web.CustomerTier;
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

    record PolicyUpdate(@NotNull CustomerTier tier, @NotNull TicketPriority priority,
                        @Min(1) @Max(ONE_YEAR) int firstResponseMinutes,
                        @Min(1) @Max(ONE_YEAR) int resolutionMinutes,
                        boolean businessHours) {
    }

    /** timeZone: an IANA id such as Europe/Prague. */
    record ScheduleUpdate(@NotBlank @Size(max = 64) String timeZone, @NotEmpty @Size(max = 7) List<@NotNull DayOfWeek> days,
                          @NotNull LocalTime start, @NotNull LocalTime end) {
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
    List<PolicyView> updateSlaPolicies(@RequestBody @Size(max = 12) List<@Valid PolicyUpdate> updates) {
        return sla.updatePolicies(updates.stream().map(u -> new PolicyView(u.tier(), u.priority(), u.firstResponseMinutes(),
                u.resolutionMinutes(), u.businessHours())).toList());
    }

    /** SL-5: the working week that business-hours policies count. */
    @GetMapping("/schedule")
    ScheduleView getSlaSchedule() {
        return sla.schedule();
    }

    @PutMapping("/schedule")
    @PreAuthorize("hasRole('TENANT_ADMIN')")
    ScheduleView updateSlaSchedule(@Valid @RequestBody ScheduleUpdate req) {
        try {
            return sla.updateSchedule(new ScheduleView(req.timeZone(), req.days(), req.start(), req.end()));
        } catch (DateTimeException | IllegalArgumentException e) { // unknown zone, or start not before end
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** SL-2: clocks for a page of tickets in one call (the queue passes the ids it is showing). */
    @GetMapping("/timers")
    List<TimerView> listSlaTimers(@RequestParam @Size(max = 100) List<UUID> ticketIds) {
        return sla.timers(ticketIds);
    }
}

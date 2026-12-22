package com.supportflow.sla;

import com.supportflow.sla.SlaEvents.SlaMet;
import com.supportflow.sla.SlaTimer.TimerView;
import com.supportflow.tenancy.TenantContext;
import com.supportflow.tickets.TicketPriority;
import com.supportflow.tickets.TicketStatus;
import com.supportflow.web.CustomerTier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The clock rules (requirements §5.3). Runs inside a bound tenant.
 * <ul>
 *   <li>Targets come from the policy of the ticket's tier (SL-1, fixed when the ticket opened) and priority.</li>
 *   <li>A policy counts 24/7 or in the company's business hours (SL-5).</li>
 *   <li>First response is met by the first public staff reply.</li>
 *   <li>Resolution is met when the ticket is RESOLVED; reopening un-meets it.</li>
 *   <li>SL-4: the clocks pause while the ticket is PENDING or RESOLVED and stop when CLOSED.</li>
 * </ul>
 */
@Service
public class SlaService {

    /** STANDARD targets until the company sets its own (minutes): first response, resolution. */
    static final Map<TicketPriority, int[]> DEFAULTS = Map.of(
            TicketPriority.URGENT, new int[]{60, 4 * 60},
            TicketPriority.HIGH, new int[]{4 * 60, 24 * 60},
            TicketPriority.NORMAL, new int[]{8 * 60, 3 * 24 * 60},
            TicketPriority.LOW, new int[]{24 * 60, 5 * 24 * 60});

    /** Default targets of the better tiers: BUSINESS twice as fast as STANDARD, ENTERPRISE four times. */
    private static final Map<CustomerTier, Integer> DEFAULT_DIVISOR = Map.of(
            CustomerTier.STANDARD, 1, CustomerTier.BUSINESS, 2, CustomerTier.ENTERPRISE, 4);

    /** Until the company sets its own working week. */
    static final SlaCalendar.BusinessHours DEFAULT_HOURS = new SlaCalendar.BusinessHours(ZoneId.of("UTC"), // not ZoneOffset.UTC: its id is "Z", not a time zone name
            EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(9, 0), LocalTime.of(17, 0));

    private static final Set<TicketStatus> CLOCK_STOPPED = EnumSet.of(TicketStatus.PENDING, TicketStatus.RESOLVED, TicketStatus.CLOSED);

    private final SlaPolicyRepository policies;
    private final SlaScheduleRepository schedules;
    private final SlaTimerRepository timers;
    private final ApplicationEventPublisher events;

    SlaService(SlaPolicyRepository policies, SlaScheduleRepository schedules, SlaTimerRepository timers,
               ApplicationEventPublisher events) {
        this.policies = policies;
        this.schedules = schedules;
        this.timers = timers;
        this.events = events;
    }

    private void meet(SlaTimer timer, Instant at) {
        if (timer.meet(at)) {
            events.publishEvent(new SlaMet(TenantContext.current().orElseThrow(), timer.ticketId(), timer.ticketNumber(),
                    timer.kind(), timer.dueAt(), at));
        }
    }

    public record PolicyView(CustomerTier tier, TicketPriority priority, int firstResponseMinutes, int resolutionMinutes,
                             boolean businessHours) {
    }

    /** SL-5: the working week. days: e.g. [MONDAY, ..., FRIDAY]; times are local to the zone. */
    public record ScheduleView(String timeZone, List<DayOfWeek> days, LocalTime start, LocalTime end) {
    }

    @Transactional(readOnly = true)
    public List<PolicyView> policies() {
        return Arrays.stream(CustomerTier.values())
                .flatMap(tier -> Arrays.stream(TicketPriority.values()).map(priority -> policy(tier, priority)))
                .toList();
    }

    @Transactional
    public List<PolicyView> updatePolicies(Collection<PolicyView> changes) {
        for (PolicyView change : changes) {
            SlaPolicy policy = policies.findByTierAndPriority(change.tier(), change.priority())
                    .orElseGet(() -> new SlaPolicy(change.tier(), change.priority()));
            policy.update(change.firstResponseMinutes(), change.resolutionMinutes(), change.businessHours());
            policies.save(policy); // a new row is inserted with its values, never as 0/0 first
        }
        return policies();
    }

    @Transactional(readOnly = true)
    public ScheduleView schedule() {
        SlaCalendar.BusinessHours hours = businessHours();
        return new ScheduleView(hours.zone().getId(), hours.days().stream().sorted().toList(), hours.start(), hours.end());
    }

    /**
     * New schedule for clocks started or changed from now on. ponytail: running clocks keep their due time until their
     * next pause, resume or priority change; recomputing every open timer here is the upgrade if that ever matters.
     */
    @Transactional
    public ScheduleView updateSchedule(ScheduleView view) {
        SlaCalendar.BusinessHours hours = new SlaCalendar.BusinessHours(ZoneId.of(view.timeZone()), Set.copyOf(view.days()),
                view.start(), view.end());
        schedules.findFirstBy().ifPresentOrElse(s -> s.update(hours), () -> schedules.save(new SlaSchedule(hours)));
        return schedule();
    }

    @Transactional(readOnly = true)
    public List<TimerView> timers(Collection<UUID> ticketIds) {
        Instant now = Instant.now();
        return timers.findByTicketIdIn(ticketIds).stream().map(t -> t.toView(now)).toList();
    }

    // ---- reactions to ticket events (called by SlaTicketListener) ----

    @Transactional
    void ticketCreated(UUID ticketId, long number, TicketPriority priority, CustomerTier tier, Instant at) {
        if (!timers.findByTicketId(ticketId).isEmpty()) {
            return; // event delivered twice (retry): already done
        }
        PolicyView policy = policy(tier, priority);
        SlaCalendar calendar = calendar(policy.businessHours());
        timers.save(new SlaTimer(ticketId, number, SlaKind.FIRST_RESPONSE, tier, at, policy.firstResponseMinutes(),
                policy.businessHours(), calendar));
        timers.save(new SlaTimer(ticketId, number, SlaKind.RESOLUTION, tier, at, policy.resolutionMinutes(),
                policy.businessHours(), calendar));
    }

    @Transactional
    void staffReplied(UUID ticketId, Instant at) {
        timers.findByTicketId(ticketId).stream().filter(t -> t.kind() == SlaKind.FIRST_RESPONSE).forEach(t -> meet(t, at));
    }

    @Transactional
    void statusChanged(UUID ticketId, TicketStatus to, Instant at) {
        for (SlaTimer timer : timers.findByTicketId(ticketId)) {
            if (to == TicketStatus.RESOLVED && timer.kind() == SlaKind.RESOLUTION) {
                meet(timer, at);
            }
            if (CLOCK_STOPPED.contains(to)) {
                timer.pause(at);
            } else {
                if (timer.kind() == SlaKind.RESOLUTION) {
                    timer.unmeet(); // reopened
                }
                timer.resume(at, calendar(timer.businessHours()));
            }
        }
    }

    @Transactional
    void priorityChanged(UUID ticketId, TicketPriority to) {
        Instant now = Instant.now();
        for (SlaTimer timer : timers.findByTicketId(ticketId)) {
            PolicyView policy = policy(timer.tier(), to);
            timer.retarget(timer.kind() == SlaKind.FIRST_RESPONSE ? policy.firstResponseMinutes() : policy.resolutionMinutes(),
                    policy.businessHours(), now, calendar(policy.businessHours()));
        }
    }

    private SlaCalendar calendar(boolean businessHours) {
        return businessHours ? businessHours() : SlaCalendar.ALWAYS;
    }

    private SlaCalendar.BusinessHours businessHours() {
        return schedules.findFirstBy().map(SlaSchedule::toCalendar).orElse(DEFAULT_HOURS);
    }

    private PolicyView policy(CustomerTier tier, TicketPriority priority) {
        return policies.findByTierAndPriority(tier, priority)
                .map(p -> new PolicyView(tier, priority, p.firstResponseMinutes(), p.resolutionMinutes(), p.businessHours()))
                .orElseGet(() -> {
                    int divisor = DEFAULT_DIVISOR.get(tier);
                    return new PolicyView(tier, priority, DEFAULTS.get(priority)[0] / divisor, DEFAULTS.get(priority)[1] / divisor, false);
                });
    }
}

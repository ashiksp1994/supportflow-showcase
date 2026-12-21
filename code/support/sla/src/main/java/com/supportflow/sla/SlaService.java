package com.supportflow.sla;

import com.supportflow.sla.SlaTimer.TimerView;
import com.supportflow.tickets.TicketPriority;
import com.supportflow.tickets.TicketStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.supportflow.sla.SlaEvents.SlaMet;
import com.supportflow.tenancy.TenantContext;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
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
 *   <li>First response is met by the first public staff reply.</li>
 *   <li>Resolution is met when the ticket is RESOLVED; reopening un-meets it.</li>
 *   <li>SL-4: the clocks pause while the ticket is PENDING or RESOLVED and stop when CLOSED.</li>
 * </ul>
 */
@Service
public class SlaService {

    /** Used until a tenant sets its own (minutes): first response, resolution. */
    static final Map<TicketPriority, int[]> DEFAULTS = Map.of(
            TicketPriority.URGENT, new int[]{60, 4 * 60},
            TicketPriority.HIGH, new int[]{4 * 60, 24 * 60},
            TicketPriority.NORMAL, new int[]{8 * 60, 3 * 24 * 60},
            TicketPriority.LOW, new int[]{24 * 60, 5 * 24 * 60});

    private static final Set<TicketStatus> CLOCK_STOPPED = EnumSet.of(TicketStatus.PENDING, TicketStatus.RESOLVED, TicketStatus.CLOSED);

    private final SlaPolicyRepository policies;
    private final SlaTimerRepository timers;
    private final ApplicationEventPublisher events;

    SlaService(SlaPolicyRepository policies, SlaTimerRepository timers, ApplicationEventPublisher events) {
        this.policies = policies;
        this.timers = timers;
        this.events = events;
    }

    private void meet(SlaTimer timer, Instant at) {
        if (timer.meet(at)) {
            events.publishEvent(new SlaMet(TenantContext.current().orElseThrow(), timer.ticketId(), timer.ticketNumber(),
                    timer.kind(), timer.dueAt(), at));
        }
    }

    public record PolicyView(TicketPriority priority, int firstResponseMinutes, int resolutionMinutes) {
    }

    @Transactional(readOnly = true)
    public List<PolicyView> policies() {
        return Arrays.stream(TicketPriority.values()).map(this::policy).toList();
    }

    @Transactional
    public List<PolicyView> updatePolicies(Collection<PolicyView> changes) {
        for (PolicyView change : changes) {
            policies.findByPriority(change.priority()).ifPresentOrElse(
                    p -> p.update(change.firstResponseMinutes(), change.resolutionMinutes()),
                    () -> policies.save(new SlaPolicy(change.priority(), change.firstResponseMinutes(), change.resolutionMinutes())));
        }
        return policies();
    }

    @Transactional(readOnly = true)
    public List<TimerView> timers(Collection<UUID> ticketIds) {
        Instant now = Instant.now();
        return timers.findByTicketIdIn(ticketIds).stream().map(t -> t.toView(now)).toList();
    }

    // ---- reactions to ticket events (called by SlaTicketListener) ----

    @Transactional
    void ticketCreated(UUID ticketId, long number, TicketPriority priority, Instant at) {
        if (!timers.findByTicketId(ticketId).isEmpty()) {
            return; // event delivered twice (retry): already done
        }
        PolicyView policy = policy(priority);
        timers.save(new SlaTimer(ticketId, number, SlaKind.FIRST_RESPONSE, at, policy.firstResponseMinutes()));
        timers.save(new SlaTimer(ticketId, number, SlaKind.RESOLUTION, at, policy.resolutionMinutes()));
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
                timer.resume(at);
            }
        }
    }

    @Transactional
    void priorityChanged(UUID ticketId, TicketPriority to) {
        PolicyView policy = policy(to);
        Instant now = Instant.now();
        for (SlaTimer timer : timers.findByTicketId(ticketId)) {
            timer.retarget(timer.kind() == SlaKind.FIRST_RESPONSE ? policy.firstResponseMinutes() : policy.resolutionMinutes(), now);
        }
    }

    private PolicyView policy(TicketPriority priority) {
        return policies.findByPriority(priority)
                .map(p -> new PolicyView(priority, p.firstResponseMinutes(), p.resolutionMinutes()))
                .orElseGet(() -> new PolicyView(priority, DEFAULTS.get(priority)[0], DEFAULTS.get(priority)[1]));
    }
}

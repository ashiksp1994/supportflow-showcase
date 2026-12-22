package com.supportflow.sla;

import com.supportflow.web.CustomerTier;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * One deadline of one ticket. The clock runs from {@code startedAt}, minus any time spent paused, counted in the
 * timer's calendar (24/7, or business hours when its policy says so):
 * <pre>dueAt = calendar.plus(startedAt, target + pausedSeconds)</pre>
 * {@code warnAt} (80% used) and {@code dueAt} are stored, not computed, so the scanner can find work with an index.
 */
@Entity
@Table(name = "sla_timers")
class SlaTimer {

    private static final double WARN_AT = 0.8;

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(nullable = false, updatable = false)
    private UUID ticketId;

    @Column(nullable = false, updatable = false)
    private long ticketNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private SlaKind kind;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    /** SL-1: the requester's tier when the ticket was opened. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private CustomerTier tier;

    /** SL-5: counted in business hours (the policy's choice when the target was last set). */
    private boolean businessHours;

    private int targetMinutes;
    /** Paused time in this timer's calendar: a weekend inside a pause doesn't count twice. */
    private long pausedSeconds;
    private @Nullable Instant pausedAt;

    @Column(nullable = false)
    private Instant warnAt;

    @Column(nullable = false)
    private Instant dueAt;

    private @Nullable Instant metAt;
    private @Nullable Instant warnedAt;
    private @Nullable Instant breachedAt;

    protected SlaTimer() {
    }

    SlaTimer(UUID ticketId, long ticketNumber, SlaKind kind, CustomerTier tier, Instant startedAt, int targetMinutes,
             boolean businessHours, SlaCalendar calendar) {
        this.ticketId = ticketId;
        this.ticketNumber = ticketNumber;
        this.kind = kind;
        this.tier = tier;
        this.startedAt = startedAt;
        retarget(targetMinutes, businessHours, startedAt, calendar);
    }

    void pause(Instant at) {
        if (pausedAt == null) {
            pausedAt = at;
        }
    }

    void resume(Instant at, SlaCalendar calendar) {
        if (pausedAt != null) {
            pausedSeconds += calendar.between(pausedAt, at).toSeconds();
            pausedAt = null;
            recompute(at, calendar);
        }
    }

    /** True if this call met it (not already met). */
    boolean meet(Instant at) {
        if (metAt != null) {
            return false;
        }
        metAt = at;
        return true;
    }

    UUID ticketId() { return ticketId; }
    long ticketNumber() { return ticketNumber; }
    Instant dueAt() { return dueAt; }

    void unmeet() {
        metAt = null;
    }

    /**
     * New target (priority changed). Warnings/breaches that are no longer true are cleared. ponytail: if the policy
     * switches between 24/7 and business hours, earlier paused time keeps the old calendar's count (rare, minutes off).
     */
    void retarget(int minutes, boolean businessHours, Instant now, SlaCalendar calendar) {
        targetMinutes = minutes;
        this.businessHours = businessHours;
        recompute(now, calendar);
    }

    private void recompute(Instant now, SlaCalendar calendar) {
        Duration target = Duration.ofMinutes(targetMinutes);
        Duration paused = Duration.ofSeconds(pausedSeconds);
        dueAt = calendar.plus(startedAt, target.plus(paused));
        warnAt = calendar.plus(startedAt, target.multipliedBy(Math.round(WARN_AT * 100)).dividedBy(100).plus(paused));
        if (now.isBefore(warnAt)) warnedAt = null;
        if (now.isBefore(dueAt)) breachedAt = null;
    }

    SlaKind kind() { return kind; }
    CustomerTier tier() { return tier; }
    boolean businessHours() { return businessHours; }

    TimerView toView(Instant now) {
        SlaState state;
        if (metAt != null) state = breachedAt != null || metAt.isAfter(dueAt) ? SlaState.MET_LATE : SlaState.MET;
        else if (breachedAt != null || !now.isBefore(dueAt)) state = SlaState.BREACHED;
        else if (pausedAt != null) state = SlaState.PAUSED;
        else if (!now.isBefore(warnAt)) state = SlaState.AT_RISK;
        else state = SlaState.ON_TRACK;
        return new TimerView(ticketId, kind, state, dueAt, targetMinutes, metAt, pausedAt, tier, businessHours);
    }

    public enum SlaState { ON_TRACK, AT_RISK, BREACHED, PAUSED, MET, MET_LATE }

    /** What the UI shows. Remaining time is computed in the browser from dueAt, so it can tick. */
    public record TimerView(UUID ticketId, SlaKind kind, SlaState state, Instant dueAt, int targetMinutes,
                            @Nullable Instant metAt, @Nullable Instant pausedAt, CustomerTier tier, boolean businessHours) {
    }
}

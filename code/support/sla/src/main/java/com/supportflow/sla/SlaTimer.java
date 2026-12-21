package com.supportflow.sla;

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
 * One deadline of one ticket. The clock runs from {@code startedAt}, minus any time spent paused:
 * <pre>dueAt = startedAt + target + pausedSeconds</pre>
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

    private int targetMinutes;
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

    SlaTimer(UUID ticketId, long ticketNumber, SlaKind kind, Instant startedAt, int targetMinutes) {
        this.ticketId = ticketId;
        this.ticketNumber = ticketNumber;
        this.kind = kind;
        this.startedAt = startedAt;
        retarget(targetMinutes, startedAt);
    }

    void pause(Instant at) {
        if (pausedAt == null) {
            pausedAt = at;
        }
    }

    void resume(Instant at) {
        if (pausedAt != null) {
            pausedSeconds += Math.max(0, Duration.between(pausedAt, at).toSeconds());
            pausedAt = null;
            recompute(at);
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

    /** Priority changed: new target. Warnings/breaches that are no longer true are cleared. */
    void retarget(int minutes, Instant now) {
        targetMinutes = minutes;
        recompute(now);
    }

    private void recompute(Instant now) {
        Duration target = Duration.ofMinutes(targetMinutes);
        dueAt = startedAt.plus(target).plusSeconds(pausedSeconds);
        warnAt = dueAt.minus(target.multipliedBy(Math.round((1 - WARN_AT) * 100)).dividedBy(100));
        if (now.isBefore(warnAt)) warnedAt = null;
        if (now.isBefore(dueAt)) breachedAt = null;
    }

    SlaKind kind() { return kind; }

    TimerView toView(Instant now) {
        SlaState state;
        if (metAt != null) state = breachedAt != null || metAt.isAfter(dueAt) ? SlaState.MET_LATE : SlaState.MET;
        else if (breachedAt != null || !now.isBefore(dueAt)) state = SlaState.BREACHED;
        else if (pausedAt != null) state = SlaState.PAUSED;
        else if (!now.isBefore(warnAt)) state = SlaState.AT_RISK;
        else state = SlaState.ON_TRACK;
        return new TimerView(ticketId, kind, state, dueAt, targetMinutes, metAt, pausedAt);
    }

    public enum SlaState { ON_TRACK, AT_RISK, BREACHED, PAUSED, MET, MET_LATE }

    /** What the UI shows. Remaining time is computed in the browser from dueAt, so it can tick. */
    public record TimerView(UUID ticketId, SlaKind kind, SlaState state, Instant dueAt, int targetMinutes,
                            @Nullable Instant metAt, @Nullable Instant pausedAt) {
    }
}

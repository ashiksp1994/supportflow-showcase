package com.supportflow.sla;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.TenantId;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** SL-5: the company's working week, used by policies that count business hours. One per tenant. */
@Entity
@Table(name = "sla_schedules")
class SlaSchedule {

    @Id
    private UUID id = UUID.randomUUID();

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    private String timeZone;
    private String workDays;
    private LocalTime startTime;
    private LocalTime endTime;

    protected SlaSchedule() {
    }

    SlaSchedule(SlaCalendar.BusinessHours hours) {
        update(hours);
    }

    void update(SlaCalendar.BusinessHours hours) {
        timeZone = hours.zone().getId();
        workDays = hours.days().stream().sorted().map(DayOfWeek::name).collect(Collectors.joining(","));
        startTime = hours.start();
        endTime = hours.end();
    }

    SlaCalendar.BusinessHours toCalendar() {
        Set<DayOfWeek> days = Arrays.stream(workDays.split(",")).map(DayOfWeek::valueOf).collect(Collectors.toSet());
        return new SlaCalendar.BusinessHours(ZoneId.of(timeZone), days, startTime, endTime);
    }
}

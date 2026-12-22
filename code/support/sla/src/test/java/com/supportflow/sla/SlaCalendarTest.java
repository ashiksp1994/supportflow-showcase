package com.supportflow.sla;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SL-5: plain unit test of the clock arithmetic. */
class SlaCalendarTest {

    static final ZoneId PRAGUE = ZoneId.of("Europe/Prague");
    static final SlaCalendar OFFICE = new SlaCalendar.BusinessHours(PRAGUE,
            EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), LocalTime.of(9, 0), LocalTime.of(17, 0));

    static Instant prague(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(PRAGUE).toInstant();
    }

    @Test
    void alwaysIsPlainArithmetic() {
        Instant start = Instant.parse("2026-12-18T16:00:00Z");
        assertThat(SlaCalendar.ALWAYS.plus(start, Duration.ofHours(4))).isEqualTo(Instant.parse("2026-12-18T20:00:00Z"));
        assertThat(SlaCalendar.ALWAYS.between(start, start.plusSeconds(90))).isEqualTo(Duration.ofSeconds(90));
        assertThat(SlaCalendar.ALWAYS.between(start, start.minusSeconds(90))).isEqualTo(Duration.ZERO);
    }

    @Test
    void fridayAfternoonPlusFourHoursIsMondayNoon() {
        assertThat(OFFICE.plus(prague("2026-12-18T16:00"), Duration.ofHours(4))).isEqualTo(prague("2026-12-21T12:00"));
    }

    @Test
    void timeBeforeOpeningAndAtNightDoesNotCount() {
        assertThat(OFFICE.plus(prague("2026-12-21T07:00"), Duration.ofHours(1))).isEqualTo(prague("2026-12-21T10:00"));
        assertThat(OFFICE.plus(prague("2026-12-21T22:00"), Duration.ofMinutes(30))).isEqualTo(prague("2026-12-22T09:30"));
    }

    @Test
    void betweenCountsOnlyOpeningHours() {
        assertThat(OFFICE.between(prague("2026-12-18T16:00"), prague("2026-12-21T10:00"))).isEqualTo(Duration.ofHours(2));
        assertThat(OFFICE.between(prague("2026-12-19T10:00"), prague("2026-12-20T18:00"))).isEqualTo(Duration.ZERO); // weekend
        assertThat(OFFICE.between(prague("2026-12-21T10:00"), prague("2026-12-21T09:00"))).isEqualTo(Duration.ZERO);
    }

    @Test
    void plusAndBetweenAgree() {
        Instant from = prague("2026-12-17T11:15");
        Instant due = OFFICE.plus(from, Duration.ofHours(13));
        assertThat(OFFICE.between(from, due)).isEqualTo(Duration.ofHours(13));
    }

    @Test
    void openingHoursFollowTheLocalClockAcrossDaylightSaving() {
        // Prague moves to summer time on Sunday 29 March 2026: Friday is UTC+1, Monday UTC+2.
        Instant due = OFFICE.plus(prague("2026-03-27T16:00"), Duration.ofHours(4));
        assertThat(due).isEqualTo(prague("2026-03-30T12:00")).isEqualTo(Instant.parse("2026-03-30T10:00:00Z"));
    }

    @Test
    void rejectsAnEmptyWeekOrAnEndBeforeTheStart() {
        assertThatThrownBy(() -> new SlaCalendar.BusinessHours(PRAGUE, Set.of(), LocalTime.of(9, 0), LocalTime.of(17, 0)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SlaCalendar.BusinessHours(PRAGUE, Set.of(DayOfWeek.MONDAY), LocalTime.of(17, 0), LocalTime.of(9, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

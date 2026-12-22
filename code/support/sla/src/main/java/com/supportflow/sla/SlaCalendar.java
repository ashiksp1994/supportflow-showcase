package com.supportflow.sla;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

/**
 * Which time counts towards an SLA (SL-5). The clock arithmetic in {@link SlaTimer} goes through these two operations,
 * so a 24/7 policy and a business-hours policy share every other rule (pause, priority change, warnings).
 */
sealed interface SlaCalendar {

    /** The moment {@code work} of counted time after {@code from}. */
    Instant plus(Instant from, Duration work);

    /** Counted time between two moments (zero if {@code to} is not after {@code from}). */
    Duration between(Instant from, Instant to);

    /** Every second counts: plain arithmetic, the behaviour before SL-5. */
    SlaCalendar ALWAYS = new Always();

    record Always() implements SlaCalendar {
        public Instant plus(Instant from, Duration work) {
            return from.plus(work);
        }

        public Duration between(Instant from, Instant to) {
            return to.isAfter(from) ? Duration.between(from, to) : Duration.ZERO;
        }
    }

    /**
     * Only the given days, from {@code start} to {@code end}, in the company's time zone. Times are the office's wall
     * clock (ZonedDateTime), so opening hours stay 09:00-17:00 local across daylight-saving changes, while the UTC
     * instants shift by an hour. ponytail: no public holidays yet; they would be a Set&lt;LocalDate&gt; skipped here.
     */
    record BusinessHours(ZoneId zone, Set<DayOfWeek> days, LocalTime start, LocalTime end) implements SlaCalendar {

        public BusinessHours {
            if (days.isEmpty() || !start.isBefore(end)) {
                throw new IllegalArgumentException("Business hours need at least one day and a start before the end");
            }
            days = Set.copyOf(days);
        }

        public Instant plus(Instant from, Duration work) {
            long remaining = work.toSeconds();
            ZonedDateTime t = from.atZone(zone);
            while (true) {
                LocalDate day = t.toLocalDate();
                if (days.contains(day.getDayOfWeek())) {
                    ZonedDateTime open = day.atTime(start).atZone(zone);
                    ZonedDateTime close = day.atTime(end).atZone(zone);
                    if (t.isBefore(open)) {
                        t = open;
                    }
                    if (t.isBefore(close)) {
                        long available = Duration.between(t, close).toSeconds();
                        if (remaining <= available) {
                            return t.plusSeconds(remaining).toInstant();
                        }
                        remaining -= available;
                    }
                }
                t = day.plusDays(1).atStartOfDay(zone);
            }
        }

        public Duration between(Instant from, Instant to) {
            if (!to.isAfter(from)) {
                return Duration.ZERO;
            }
            long seconds = 0;
            LocalDate last = to.atZone(zone).toLocalDate();
            for (LocalDate day = from.atZone(zone).toLocalDate(); !day.isAfter(last); day = day.plusDays(1)) {
                if (days.contains(day.getDayOfWeek())) {
                    Instant open = max(day.atTime(start).atZone(zone).toInstant(), from);
                    Instant close = min(day.atTime(end).atZone(zone).toInstant(), to);
                    if (close.isAfter(open)) {
                        seconds += Duration.between(open, close).toSeconds();
                    }
                }
            }
            return Duration.ofSeconds(seconds);
        }

        private static Instant max(Instant a, Instant b) {
            return a.isAfter(b) ? a : b;
        }

        private static Instant min(Instant a, Instant b) {
            return a.isBefore(b) ? a : b;
        }
    }
}

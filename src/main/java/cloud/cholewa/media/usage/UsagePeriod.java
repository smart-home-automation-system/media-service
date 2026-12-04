package cloud.cholewa.media.usage;

import cloud.cholewa.media.error.InvalidPeriodException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The days a usage read covers - of the treadmill (HAS-540) and of a television (HAS-535) - {@code from} and {@code to}
 * both included, at most {@link #LONGEST} days; 400 {@code INVALID_PERIOD} otherwise. Which day a session counts on is
 * the rule of each read: a session of the treadmill belongs to the day it started on, the time of a television is split
 * at midnight.
 */
public record UsagePeriod(LocalDate from, LocalDate to) {

    static final int LONGEST = 92;

    public UsagePeriod {
        if (from.isAfter(to)) {
            throw new InvalidPeriodException("from " + from + " is after to " + to);
        }
        if (days(from, to) > LONGEST) {
            throw new InvalidPeriodException("A period has at most " + LONGEST + " days, from " + from
                + " to " + to + " has " + days(from, to));
        }
    }

    public static UsagePeriod day(final LocalDate day) {
        return new UsagePeriod(day, day);
    }

    //the first moment of the period
    public LocalDateTime start() {
        return from.atStartOfDay();
    }

    //the first moment after the period
    public LocalDateTime end() {
        return to.plusDays(1).atStartOfDay();
    }

    private static long days(final LocalDate from, final LocalDate to) {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }
}

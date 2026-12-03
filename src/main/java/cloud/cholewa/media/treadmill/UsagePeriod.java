package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.error.TreadmillException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/**
 * The days a read of the treadmill covers (HAS-540), {@code from} and {@code to} both included, at most
 * {@link #LONGEST} days. A session belongs to the day it started on.
 */
public record UsagePeriod(LocalDate from, LocalDate to) {

    static final int LONGEST = 92;

    public UsagePeriod {
        if (from.isAfter(to)) {
            throw new TreadmillException.InvalidPeriod("from " + from + " is after to " + to);
        }
        if (days(from, to) > LONGEST) {
            throw new TreadmillException.InvalidPeriod("A period has at most " + LONGEST + " days, from " + from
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

package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.usage.UsagePeriod;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What the reads of the treadmill (HAS-540) make of the stored sessions - without a database. An open session whose last
 * sight is older than the pause is not known to go on (the plug stopped answering, or no reading came since): it is read
 * as ended at its last sight, as the tracker will end it at its next reading that answers.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TreadmillUsage {

    //the seconds of a session, its pauses included, counted in the zone of the house (the times are its local time), so
    //an hour the clocks skip or repeat is counted as it passed; never below zero (a session that started in the repeated
    //hour and ended after the change reads its end before its start)
    public static long seconds(final TreadmillSession session) {
        final LocalDateTime end = session.endedAt() != null ? session.endedAt() : session.lastSeenAt();
        final ZoneId zone = ZoneId.systemDefault();
        return Math.max(0, Duration.between(session.startedAt().atZone(zone), end.atZone(zone)).toSeconds());
    }

    //whether an open session still lasts at a time
    public static boolean lasts(final LocalDateTime lastSeenAt, final LocalDateTime now, final Duration pause) {
        return !lastSeenAt.plus(pause).isBefore(now);
    }

    public static long totalSeconds(final List<TreadmillSession> sessions) {
        return sessions.stream().mapToLong(TreadmillUsage::seconds).sum();
    }

    public static TreadmillSessionResponse session(final TreadmillSession session, final LocalDateTime now,
                                                   final Duration pause) {
        return new TreadmillSessionResponse(session.id(), session.startedAt(), endedAt(session, now, pause),
            seconds(session), rounded(session.energyWh()));
    }

    //every day of the period, the earliest first
    public static List<TreadmillDayResponse> days(final UsagePeriod period, final List<TreadmillSession> sessions) {
        final Map<LocalDate, List<TreadmillSession>> byDay = sessions.stream()
            .collect(Collectors.groupingBy(session -> session.startedAt().toLocalDate()));
        return period.from().datesUntil(period.to().plusDays(1))
            .map(day -> day(day, byDay.getOrDefault(day, List.of())))
            .toList();
    }

    private static TreadmillDayResponse day(final LocalDate day, final List<TreadmillSession> sessions) {
        return new TreadmillDayResponse(day, sessions.size(), totalSeconds(sessions),
            //the sum of the sessions as they are answered, so a day is never 0.1 Wh off its sessions
            rounded(sessions.stream().mapToDouble(session -> rounded(session.energyWh())).sum()));
    }

    private static LocalDateTime endedAt(final TreadmillSession session, final LocalDateTime now, final Duration pause) {
        if (session.endedAt() != null) {
            return session.endedAt();
        }
        return lasts(session.lastSeenAt(), now, pause) ? null : session.lastSeenAt();
    }

    private static double rounded(final double energyWh) {
        return Math.round(energyWh * 10) / 10.0;
    }
}

package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.error.TreadmillException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

//HAS-540: what the reads make of the stored sessions, and the period they cover
class TreadmillUsageTest {

    private static final Duration PAUSE = Duration.ofMinutes(3);
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 3, 19, 0, 0);

    @Test
    void should_count_an_ended_session_from_its_start_to_its_end() {
        assertThat(TreadmillUsage.seconds(ended(1, START, 39, 164.0))).isEqualTo(39 * 60);
    }

    @Test
    void should_count_an_open_session_to_its_last_sight() {
        final TreadmillSession open = new TreadmillSession(1, START, START.plusMinutes(10), null, 50.0);

        assertThat(TreadmillUsage.seconds(open)).isEqualTo(600);
    }

    //the clocks going back an hour: never a negative duration
    @Test
    void should_never_count_below_zero() {
        assertThat(TreadmillUsage.seconds(ended(1, START, -50, 1.0))).isZero();
    }

    //an open session seen within the pause lasts - no end; one not seen for longer is read as ended at its last sight
    @Test
    void should_leave_out_the_end_of_a_session_that_lasts_only() {
        final TreadmillSession open = new TreadmillSession(4, START, START.plusMinutes(10), null, 50.04);

        assertThat(TreadmillUsage.session(open, START.plusMinutes(13), PAUSE))
            .isEqualTo(new TreadmillSessionResponse(4, START, null, 600, 50.0));
        assertThat(TreadmillUsage.session(open, START.plusMinutes(13).plusSeconds(1), PAUSE))
            .isEqualTo(new TreadmillSessionResponse(4, START, START.plusMinutes(10), 600, 50.0));
    }

    //every day of the period, a day without a session included; a session belongs to the day it started on
    @Test
    void should_sum_the_sessions_of_every_day_of_the_period() {
        final List<TreadmillSession> sessions = List.of(
            ended(1, START, 30, 100.04),
            ended(2, START.plusHours(1), 10, 20.04),
            ended(3, LocalDateTime.of(2026, 12, 5, 23, 50), 30, 64.0));
        final UsagePeriod period = new UsagePeriod(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 6));

        assertThat(TreadmillUsage.days(period, sessions)).containsExactly(
            new TreadmillDayResponse(LocalDate.of(2026, 12, 3), 2, 40 * 60, 120.0),
            new TreadmillDayResponse(LocalDate.of(2026, 12, 4), 0, 0, 0.0),
            new TreadmillDayResponse(LocalDate.of(2026, 12, 5), 1, 30 * 60, 64.0),
            new TreadmillDayResponse(LocalDate.of(2026, 12, 6), 0, 0, 0.0));
    }

    @Test
    void should_cover_whole_days_of_the_period() {
        final UsagePeriod period = new UsagePeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3));

        assertThat(period.start()).isEqualTo(LocalDateTime.of(2026, 12, 1, 0, 0));
        assertThat(period.end()).isEqualTo(LocalDateTime.of(2026, 12, 4, 0, 0));
        assertThat(UsagePeriod.day(LocalDate.of(2026, 12, 3)).end()).isEqualTo(LocalDateTime.of(2026, 12, 4, 0, 0));
    }

    @Test
    void should_take_a_period_of_92_days_at_most() {
        final LocalDate from = LocalDate.of(2026, 9, 3);

        assertThat(new UsagePeriod(from, from.plusDays(91)).to()).isEqualTo(from.plusDays(91));
        assertThatExceptionOfType(TreadmillException.InvalidPeriod.class)
            .isThrownBy(() -> new UsagePeriod(from, from.plusDays(92)))
            .withMessageContaining("at most 92 days");
    }

    @Test
    void should_refuse_a_period_that_ends_before_it_starts() {
        final LocalDate day = LocalDate.of(2026, 12, 3);

        assertThatExceptionOfType(TreadmillException.InvalidPeriod.class)
            .isThrownBy(() -> new UsagePeriod(day, day.minusDays(1)))
            .withMessageContaining("is after");
    }

    private static TreadmillSession ended(final long id, final LocalDateTime start, final int minutes,
                                          final double energyWh) {
        return new TreadmillSession(id, start, start.plusMinutes(minutes), start.plusMinutes(minutes), energyWh);
    }
}

package cloud.cholewa.media.usage;

import cloud.cholewa.media.error.InvalidPeriodException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

//HAS-540 / HAS-535: the period of a usage read - whole days, from and to included, at most 92 days
class UsagePeriodTest {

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
        final LocalDate tooLate = from.plusDays(92);

        assertThat(new UsagePeriod(from, from.plusDays(91)).to()).isEqualTo(from.plusDays(91));
        assertThatExceptionOfType(InvalidPeriodException.class)
            .isThrownBy(() -> new UsagePeriod(from, tooLate))
            .withMessageContaining("at most 92 days");
    }

    @Test
    void should_refuse_a_period_that_ends_before_it_starts() {
        final LocalDate day = LocalDate.of(2026, 12, 3);
        final LocalDate dayBefore = day.minusDays(1);

        assertThatExceptionOfType(InvalidPeriodException.class)
            .isThrownBy(() -> new UsagePeriod(day, dayBefore))
            .withMessageContaining("is after");
    }
}

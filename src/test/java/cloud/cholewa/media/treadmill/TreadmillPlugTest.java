package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.PlugReading.Failed;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-584: the plug of the treadmill in memory keeps when a reading last saw the belt work - every reading of the tracker,
//for the rule that switches the plug off only while the belt certainly stands
class TreadmillPlugTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 4, 19, 0, 0);

    private final TreadmillPlug sut = new TreadmillPlug();

    @Test
    void should_know_nothing_before_the_first_reading() {
        assertThat(sut.latest()).isEmpty();
        assertThat(sut.lastWorkingAt()).isEmpty();
    }

    //only a reading that saw the belt work moves the last sight: standby, the relay off and a failed reading keep it
    @Test
    void should_keep_the_last_reading_that_saw_the_belt_work() {
        sut.update(new Answered(AT, true, 4.2, 1000.0, false));
        assertThat(sut.lastWorkingAt()).isEmpty();

        sut.update(new Answered(AT.plusSeconds(10), true, 320.0, 1000.1, true));
        sut.update(new Answered(AT.plusSeconds(20), true, 4.2, 1000.2, false));
        sut.update(new Failed(AT.plusSeconds(30)));
        sut.update(new Answered(AT.plusSeconds(40), false, 0.0, 1000.2, false));

        assertThat(sut.lastWorkingAt()).contains(AT.plusSeconds(10));
        assertThat(sut.latest()).contains(new Answered(AT.plusSeconds(40), false, 0.0, 1000.2, false));
    }
}

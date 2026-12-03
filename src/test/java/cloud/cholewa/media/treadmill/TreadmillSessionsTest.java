package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Seen;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-540: what a reading of the plug that answered does to the sessions of the treadmill - without a database
class TreadmillSessionsTest {

    private static final Duration PAUSE = Duration.ofMinutes(3);
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final OpenTreadmillSession OPEN = new OpenTreadmillSession(7, AT.minusMinutes(20), AT, 100.0);

    @Test
    void should_start_a_session_when_the_belt_works() {
        assertThat(TreadmillSessions.withoutSession(working(AT, 100.0))).containsExactly(new Start(AT, 100.0));
    }

    //the plug on with the belt stopped, or the plug off: no session
    @Test
    void should_start_nothing_while_the_belt_does_not_work() {
        assertThat(TreadmillSessions.withoutSession(stopped(AT, true))).isEmpty();
        assertThat(TreadmillSessions.withoutSession(stopped(AT, false))).isEmpty();
    }

    //the belt seen again: the last sight moves and the energy counted since is added
    @Test
    void should_move_the_last_sight_and_add_the_energy_counted_since() {
        assertThat(TreadmillSessions.withSession(OPEN, working(AT.plusSeconds(10), 101.5), PAUSE))
            .containsExactly(new Seen(7, AT.plusSeconds(10), 1.5, 101.5));
    }

    //a pause within the bound writes nothing; the belt working again after it continues the same session
    @Test
    void should_keep_the_session_through_a_pause_up_to_the_bound() {
        assertThat(TreadmillSessions.withSession(OPEN, stopped(AT.plusSeconds(75), true), PAUSE)).isEmpty();
        assertThat(TreadmillSessions.withSession(OPEN, stopped(AT.plus(PAUSE), false), PAUSE)).isEmpty();
        assertThat(TreadmillSessions.withSession(OPEN, working(AT.plus(PAUSE), 100.5), PAUSE))
            .containsExactly(new Seen(7, AT.plus(PAUSE), 0.5, 100.5));
    }

    //the first reading past the bound ends the session at its last sight - the belt stopped, or the plug switched off
    @Test
    void should_end_the_session_at_its_last_sight_after_a_longer_pause() {
        assertThat(TreadmillSessions.withSession(OPEN, stopped(AT.plus(PAUSE).plusSeconds(1), true), PAUSE))
            .containsExactly(new End(7, AT));
        assertThat(TreadmillSessions.withSession(OPEN, stopped(AT.plusMinutes(10), false), PAUSE))
            .containsExactly(new End(7, AT));
    }

    //a gap in the readings longer than the bound: nothing is known of it, so a belt working after it starts a new session
    @Test
    void should_start_a_new_session_after_a_gap_in_the_readings() {
        assertThat(TreadmillSessions.withSession(OPEN, working(AT.plusMinutes(5), 103.0), PAUSE))
            .containsExactly(new End(7, AT), new Start(AT.plusMinutes(5), 103.0));
    }

    //the plug restarted and its counter went back: that step adds nothing
    @Test
    void should_add_nothing_when_the_energy_counter_went_back() {
        assertThat(TreadmillSessions.withSession(OPEN, working(AT.plusSeconds(10), 0.3), PAUSE))
            .containsExactly(new Seen(7, AT.plusSeconds(10), 0.0, 0.3));
    }

    private static Answered working(final LocalDateTime at, final double energyTotal) {
        return new Answered(at, true, 320.0, energyTotal, true);
    }

    private static Answered stopped(final LocalDateTime at, final boolean output) {
        return new Answered(at, output, output ? 4.2 : 0.0, 100.0, false);
    }
}

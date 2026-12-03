package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.RuleDecision.RuleAction;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-538: the decisions of the television rule of the treadmill, without a television or a database (owner, 2026-11-28
//and 2026-12-03): on with the switch-on of the plug, the input until the television takes it, off after 10 minutes
//without the belt working - counted from the switch-on too
class RuleDecisionTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final Duration OFF_AFTER = Duration.ofMinutes(10);
    private static final RuleState IDLE_OFF = new RuleState(true, false, RulePhase.IDLE, null, null);

    private static Answered standby(final LocalDateTime at) {
        return new Answered(at, true, 4.2, 1000.0, false);
    }

    private static Answered working(final LocalDateTime at) {
        return new Answered(at, true, 320.0, 1000.0, true);
    }

    private static Answered plugOff(final LocalDateTime at) {
        return new Answered(at, false, 0.0, 1000.0, false);
    }

    private static RuleState following(final LocalDateTime startedAt, final LocalDateTime lastWorkingAt) {
        return new RuleState(true, true, RulePhase.FOLLOWING, startedAt, lastWorkingAt);
    }

    //the relay false, then true: the television is woken at once and the 10 minutes start
    @Test
    void should_wake_the_television_when_the_plug_is_switched_on() {
        final RuleDecision decision = RuleDecision.of(IDLE_OFF, standby(AT), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.WAKE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        assertThat(decision.ifFailed()).isEqualTo(decision.next());
    }

    //the first reading after a start of the pod is no switch-on - the plug may have been on for long
    @Test
    void should_take_no_first_reading_for_a_switch_on() {
        final RuleDecision decision =
            RuleDecision.of(new RuleState(true, null, RulePhase.IDLE, null, null), working(AT), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
    }

    //the switch off: the treadmill is followed by no television
    @Test
    void should_follow_nothing_while_the_rule_is_switched_off() {
        final RuleDecision decision =
            RuleDecision.of(new RuleState(false, false, RulePhase.IDLE, null, null), standby(AT), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(false, true, RulePhase.IDLE, null, null));
    }

    //a television on by hand while the plug stays off is never the rule's
    @Test
    void should_do_nothing_while_the_plug_stays_off() {
        final RuleDecision decision = RuleDecision.of(IDLE_OFF, plugOff(AT), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(IDLE_OFF);
    }

    //the input until the television takes it: taken, the rule follows; not taken, the next reading sends it again
    @Test
    void should_send_the_input_after_the_wake() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        final RuleDecision decision = RuleDecision.of(switching, standby(AT.plusSeconds(15)), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.INPUT);
        assertThat(decision.next()).isEqualTo(following(AT, AT));
        assertThat(decision.ifFailed()).isEqualTo(switching);
    }

    //not taken within the bound: given up, the television is switched off all the same
    @Test
    void should_give_up_the_input_after_its_bound() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        final RuleDecision decision =
            RuleDecision.of(switching, standby(AT.plus(RuleDecision.INPUT_BOUND)), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.GIVE_UP_INPUT);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT));
    }

    //every reading that sees the belt work moves the 10 minutes
    @Test
    void should_move_the_off_with_the_belt_working() {
        final RuleDecision decision =
            RuleDecision.of(following(AT, AT), working(AT.plusMinutes(9)), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(following(AT, AT.plusMinutes(9)));
        assertThat(decision.next().offAt(OFF_AFTER)).isEqualTo(AT.plusMinutes(19));
    }

    //an unbroken 10 minutes without the belt working: off, the rule ends
    @Test
    void should_switch_the_television_off_after_ten_minutes_without_the_belt() {
        final RuleState state = following(AT, AT.plusMinutes(30));

        assertThat(RuleDecision.of(state, standby(AT.plusMinutes(39).plusSeconds(59)), OFF_AFTER).action())
            .isEqualTo(RuleAction.NONE);

        final RuleDecision decision = RuleDecision.of(state, standby(AT.plusMinutes(40)), OFF_AFTER);
        assertThat(decision.action()).isEqualTo(RuleAction.OFF);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
        assertThat(decision.ifFailed()).isEqualTo(decision.next());
    }

    //the belt never started: the 10 minutes count from the switch-on (owner, 2026-11-28)
    @Test
    void should_switch_the_television_off_when_the_belt_never_started() {
        final RuleState state = new RuleState(true, true, RulePhase.FOLLOWING, AT, AT);

        assertThat(RuleDecision.of(state, standby(AT.plusMinutes(10)), OFF_AFTER).action()).isEqualTo(RuleAction.OFF);
    }

    //the plug switched off is no trigger of its own: without power the belt does not work, the same 10 minutes apply
    @Test
    void should_wait_the_ten_minutes_after_the_plug_is_switched_off() {
        final RuleState state = following(AT, AT.plusMinutes(30));

        final RuleDecision early = RuleDecision.of(state, plugOff(AT.plusMinutes(31)), OFF_AFTER);
        assertThat(early.action()).isEqualTo(RuleAction.NONE);
        assertThat(early.next()).isEqualTo(new RuleState(true, false, RulePhase.FOLLOWING, AT, AT.plusMinutes(30)));

        assertThat(RuleDecision.of(early.next(), plugOff(AT.plusMinutes(40)), OFF_AFTER).action())
            .isEqualTo(RuleAction.OFF);
    }

    //the plug switched on again within the 10 minutes: a new rule - woken, the input, the 10 minutes from now
    @Test
    void should_start_again_when_the_plug_is_switched_on_again() {
        final RuleState state = new RuleState(true, false, RulePhase.FOLLOWING, AT, AT.plusMinutes(30));

        final RuleDecision decision = RuleDecision.of(state, standby(AT.plusMinutes(35)), OFF_AFTER);

        assertThat(decision.action()).isEqualTo(RuleAction.WAKE);
        assertThat(decision.next()).isEqualTo(
            new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT.plusMinutes(35), AT.plusMinutes(35)));
    }

    //the off comes before the input: an off-after shorter than the bound of the input
    @Test
    void should_switch_off_before_sending_the_input() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        assertThat(RuleDecision.of(switching, standby(AT.plusMinutes(1)), Duration.ofMinutes(1)).action())
            .isEqualTo(RuleAction.OFF);
    }

    //the input given up, the television still goes off after the 10 minutes
    @Test
    void should_switch_off_a_television_that_did_not_take_the_input() {
        final RuleState failed = new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT);

        assertThat(RuleDecision.of(failed, standby(AT.plusMinutes(5)), OFF_AFTER).action()).isEqualTo(RuleAction.NONE);
        assertThat(RuleDecision.of(failed, standby(AT.plusMinutes(10)), OFF_AFTER).action()).isEqualTo(RuleAction.OFF);
    }

    //the same reading judged again decides the same - a pass that saw no new reading changes nothing
    @Test
    void should_decide_nothing_new_on_the_same_reading() {
        final RuleDecision first = RuleDecision.of(following(AT, AT), working(AT.plusMinutes(3)), OFF_AFTER);

        final RuleDecision again = RuleDecision.of(first.next(), working(AT.plusMinutes(3)), OFF_AFTER);

        assertThat(again.action()).isEqualTo(RuleAction.NONE);
        assertThat(again.next()).isEqualTo(first.next());
    }

    //a reading out of order never moves the last sight back
    @Test
    void should_never_move_the_last_sight_back() {
        final RuleDecision decision =
            RuleDecision.of(following(AT, AT.plusMinutes(5)), working(AT.plusMinutes(4)), OFF_AFTER);

        assertThat(decision.next()).isEqualTo(following(AT, AT.plusMinutes(5)));
    }
}

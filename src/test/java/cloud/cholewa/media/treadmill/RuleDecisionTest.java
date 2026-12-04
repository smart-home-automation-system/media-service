package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.RuleDecision.RuleAction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-538: the decisions of the television rule of the treadmill, without a television or a database (owner, 2026-11-28
//and 2026-12-03): on with the switch-on of the plug, the input until the television takes it, off after 5 minutes
//without the belt working (10 before HAS-584) - counted from the switch-on too. HAS-584 (owner, 2026-12-04): the plug
//after its television, only while the belt certainly stands
class RuleDecisionTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final Duration OFF_AFTER = Duration.ofMinutes(5);
    private static final double STANDBY = 8.0;
    private static final RuleState IDLE_OFF = new RuleState(true, false, RulePhase.IDLE, null, null);

    private static RuleDecision decide(final RuleState state, final Answered reading) {
        return RuleDecision.of(state, reading, OFF_AFTER, STANDBY);
    }

    private static Answered standby(final LocalDateTime at) {
        return drawing(at, 4.2);
    }

    //the relay on and a draw below the working one (20 W)
    private static Answered drawing(final LocalDateTime at, final double power) {
        return new Answered(at, true, power, 1000.0, false);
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

    private static RuleState plugNext(final boolean lastOutput) {
        return new RuleState(true, lastOutput, RulePhase.SWITCHING_PLUG_OFF, AT, AT.plusMinutes(30));
    }

    //the relay false, then true: the television is woken at once and the 5 minutes start
    @Test
    void should_wake_the_television_when_the_plug_is_switched_on() {
        final RuleDecision decision = decide(IDLE_OFF, standby(AT));

        assertThat(decision.action()).isEqualTo(RuleAction.WAKE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        assertThat(decision.ifFailed()).isEqualTo(decision.next());
    }

    //the first reading after a start of the pod is no switch-on - the plug may have been on for long
    @Test
    void should_take_no_first_reading_for_a_switch_on() {
        final RuleDecision decision = decide(new RuleState(true, null, RulePhase.IDLE, null, null), working(AT));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
    }

    //the switch off: the treadmill is followed by no television
    @Test
    void should_follow_nothing_while_the_rule_is_switched_off() {
        final RuleDecision decision = decide(new RuleState(false, false, RulePhase.IDLE, null, null), standby(AT));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(false, true, RulePhase.IDLE, null, null));
    }

    //a television on by hand while the plug stays off is never the rule's
    @Test
    void should_do_nothing_while_the_plug_stays_off() {
        final RuleDecision decision = decide(IDLE_OFF, plugOff(AT));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(IDLE_OFF);
    }

    //the input until the television takes it: taken, the rule follows; not taken, the next reading sends it again
    @Test
    void should_send_the_input_after_the_wake() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        final RuleDecision decision = decide(switching, standby(AT.plusSeconds(15)));

        assertThat(decision.action()).isEqualTo(RuleAction.INPUT);
        assertThat(decision.next()).isEqualTo(following(AT, AT));
        assertThat(decision.ifFailed()).isEqualTo(switching);
    }

    //not taken within the bound: given up, the television is switched off all the same
    @Test
    void should_give_up_the_input_after_its_bound() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        final RuleDecision decision = decide(switching, standby(AT.plus(RuleDecision.INPUT_BOUND)));

        assertThat(decision.action()).isEqualTo(RuleAction.GIVE_UP_INPUT);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT));
    }

    //every reading that sees the belt work moves the 5 minutes
    @Test
    void should_move_the_off_with_the_belt_working() {
        final RuleDecision decision = decide(following(AT, AT), working(AT.plusMinutes(4)));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(following(AT, AT.plusMinutes(4)));
        assertThat(decision.next().offAt(OFF_AFTER)).isEqualTo(AT.plusMinutes(9));
    }

    //an unbroken 5 minutes without the belt working: off. Carried out, the plug is next - the times of the rule kept;
    //failed, the rule ends and the plug is left alone
    @Test
    void should_switch_the_television_off_after_five_minutes_without_the_belt() {
        final RuleState state = following(AT, AT.plusMinutes(30));

        assertThat(decide(state, standby(AT.plusMinutes(34).plusSeconds(59))).action()).isEqualTo(RuleAction.NONE);

        final RuleDecision decision = decide(state, standby(AT.plusMinutes(35)));
        assertThat(decision.action()).isEqualTo(RuleAction.OFF);
        assertThat(decision.next()).isEqualTo(plugNext(true));
        assertThat(decision.ifFailed()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
    }

    //the belt never started: the 5 minutes count from the switch-on (owner, 2026-11-28 and 2026-12-04)
    @Test
    void should_switch_the_television_off_when_the_belt_never_started() {
        final RuleState state = new RuleState(true, true, RulePhase.FOLLOWING, AT, AT);

        final RuleDecision decision = decide(state, standby(AT.plusMinutes(5)));

        assertThat(decision.action()).isEqualTo(RuleAction.OFF);
        assertThat(decision.next().phase()).isEqualTo(RulePhase.SWITCHING_PLUG_OFF);
    }

    //the plug switched off is no trigger of its own: without power the belt does not work, the same 5 minutes apply
    @Test
    void should_wait_the_five_minutes_after_the_plug_is_switched_off() {
        final RuleState state = following(AT, AT.plusMinutes(30));

        final RuleDecision early = decide(state, plugOff(AT.plusMinutes(31)));
        assertThat(early.action()).isEqualTo(RuleAction.NONE);
        assertThat(early.next()).isEqualTo(new RuleState(true, false, RulePhase.FOLLOWING, AT, AT.plusMinutes(30)));

        assertThat(decide(early.next(), plugOff(AT.plusMinutes(35))).action()).isEqualTo(RuleAction.OFF);
    }

    //the plug switched on again within the 5 minutes: a new rule - woken, the input, the 5 minutes from now
    @Test
    void should_start_again_when_the_plug_is_switched_on_again() {
        final RuleState state = new RuleState(true, false, RulePhase.FOLLOWING, AT, AT.plusMinutes(30));

        final RuleDecision decision = decide(state, standby(AT.plusMinutes(33)));

        assertThat(decision.action()).isEqualTo(RuleAction.WAKE);
        assertThat(decision.next()).isEqualTo(
            new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT.plusMinutes(33), AT.plusMinutes(33)));
    }

    //the off comes before the input: an off-after shorter than the bound of the input
    @Test
    void should_switch_off_before_sending_the_input() {
        final RuleState switching = new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT);

        assertThat(RuleDecision.of(switching, standby(AT.plusMinutes(1)), Duration.ofMinutes(1), STANDBY).action())
            .isEqualTo(RuleAction.OFF);
    }

    //the input given up, the television still goes off after the 5 minutes
    @Test
    void should_switch_off_a_television_that_did_not_take_the_input() {
        final RuleState failed = new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT);

        assertThat(decide(failed, standby(AT.plusMinutes(3))).action()).isEqualTo(RuleAction.NONE);
        assertThat(decide(failed, standby(AT.plusMinutes(5))).action()).isEqualTo(RuleAction.OFF);
    }

    //the same reading judged again decides the same - a pass that saw no new reading changes nothing
    @Test
    void should_decide_nothing_new_on_the_same_reading() {
        final RuleDecision first = decide(following(AT, AT), working(AT.plusMinutes(3)));

        final RuleDecision again = decide(first.next(), working(AT.plusMinutes(3)));

        assertThat(again.action()).isEqualTo(RuleAction.NONE);
        assertThat(again.next()).isEqualTo(first.next());
    }

    //a reading out of order never moves the last sight back
    @Test
    void should_never_move_the_last_sight_back() {
        final RuleDecision decision = decide(following(AT, AT.plusMinutes(5)), working(AT.plusMinutes(4)));

        assertThat(decision.next()).isEqualTo(following(AT, AT.plusMinutes(5)));
    }

    //HAS-584: the television is off and the plug draws its standby - the plug is switched off, the rule ends
    @Test
    void should_switch_the_plug_off_once_the_television_is_off_and_the_belt_stands() {
        final RuleDecision decision = decide(plugNext(true), standby(AT.plusMinutes(35).plusSeconds(15)));

        assertThat(decision.action()).isEqualTo(RuleAction.PLUG_OFF);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
        assertThat(decision.ifFailed()).isEqualTo(decision.next());
    }

    //power is never taken from a working belt (owner, 2026-12-04): a belt that starts or stops draws 12 - 55 W, below the
    //working draw of 20 W too - only a draw below standby-power switches the plug off, and exactly standby-power does not
    @ParameterizedTest
    @ValueSource(doubles = {8.0, 12.0, 19.9})
    void should_leave_the_plug_on_while_it_draws_more_than_its_standby(final double power) {
        final RuleDecision decision = decide(plugNext(true), drawing(AT.plusMinutes(35).plusSeconds(15), power));

        assertThat(decision.action()).isEqualTo(RuleAction.KEEP_PLUG_ON);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
    }

    //the belt started again after the television went off: the plug is left on and the rule ends
    @Test
    void should_leave_the_plug_on_when_the_belt_works_again() {
        final RuleDecision decision = decide(plugNext(true), working(AT.plusMinutes(35).plusSeconds(15)));

        assertThat(decision.action()).isEqualTo(RuleAction.KEEP_PLUG_ON);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.IDLE, null, null));
    }

    //a reading that calls the belt working is never a standing one, whatever its draw
    @Test
    void should_leave_the_plug_on_for_a_reading_that_calls_the_belt_working() {
        final Answered reading = new Answered(AT.plusMinutes(35).plusSeconds(15), true, 4.2, 1000.0, true);

        assertThat(decide(plugNext(true), reading).action()).isEqualTo(RuleAction.KEEP_PLUG_ON);
    }

    //the plug switched off by hand meanwhile: nothing is sent, the rule ends
    @Test
    void should_send_nothing_to_a_plug_that_is_off_already() {
        final RuleDecision decision = decide(plugNext(true), plugOff(AT.plusMinutes(35).plusSeconds(15)));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, false, RulePhase.IDLE, null, null));
    }

    //the plug was off when the television went off and is switched on now: a new rule, never a switch-off
    @Test
    void should_start_again_when_the_plug_is_switched_on_before_its_switch_off() {
        final LocalDateTime at = AT.plusMinutes(35).plusSeconds(15);

        final RuleDecision decision = decide(plugNext(false), standby(at));

        assertThat(decision.action()).isEqualTo(RuleAction.WAKE);
        assertThat(decision.next()).isEqualTo(new RuleState(true, true, RulePhase.SWITCHING_INPUT, at, at));
    }

    //the switch of the rule off: neither the television nor the plug is touched
    @Test
    void should_leave_the_plug_on_while_the_rule_is_switched_off() {
        final RuleState switchedOff = new RuleState(false, true, RulePhase.SWITCHING_PLUG_OFF, AT, AT.plusMinutes(30));

        final RuleDecision decision = decide(switchedOff, standby(AT.plusMinutes(35).plusSeconds(15)));

        assertThat(decision.action()).isEqualTo(RuleAction.NONE);
        assertThat(decision.next()).isEqualTo(new RuleState(false, true, RulePhase.IDLE, null, null));
    }

    //no "the television goes off at" once it is off and the plug is next
    @Test
    void should_tell_no_off_of_the_television_while_the_plug_is_next() {
        assertThat(plugNext(true).offAt(OFF_AFTER)).isNull();
        assertThat(following(AT, AT.plusMinutes(30)).offAt(OFF_AFTER)).isEqualTo(AT.plusMinutes(35));
    }

    //the belt certainly stands only with the relay on and a known draw below standby-power
    @Test
    void should_call_the_belt_standing_only_in_the_standby_band() {
        assertThat(RuleDecision.standing(true, 4.4, STANDBY)).isTrue();
        assertThat(RuleDecision.standing(true, 7.9, STANDBY)).isTrue();
        assertThat(RuleDecision.standing(true, 8.0, STANDBY)).isFalse();
        assertThat(RuleDecision.standing(true, 42.0, STANDBY)).isFalse();
        assertThat(RuleDecision.standing(true, null, STANDBY)).isFalse();
        assertThat(RuleDecision.standing(false, 0.0, STANDBY)).isFalse();
    }
}

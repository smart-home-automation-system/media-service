package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;

import java.time.Duration;

/**
 * What the television rule of the treadmill does with one reading of the plug that answered (HAS-538), without a
 * television or a database: the command to send and the state after it - {@code next} when the command was carried out,
 * {@code ifFailed} when it was not. Judged by the time of the reading, never by the clock alone: the same reading judged
 * again decides the same, and a plug that stops answering holds the rule where it is.
 * <p>
 * Since HAS-584 the plug follows its television: an off carried out leads to {@link RulePhase#SWITCHING_PLUG_OFF}, and the
 * reading of the next pass decides whether the plug is switched off - only while the belt certainly stands
 * ({@link #standing}), since power is never taken from a working belt (owner, 2026-12-04).
 *
 * @param action   the command of this reading
 * @param next     the state once the command was carried out
 * @param ifFailed the state when it failed - the input is sent again with the next reading; a wake that failed is not
 *                 repeated; an off that failed ends the rule and leaves the plug on
 */
record RuleDecision(RuleAction action, RuleState next, RuleState ifFailed) {

    //the input is sent until the television takes it, at most this long after the switch-on: the LG was on within 25 s of
    //the start of the wake in every test (HAS-532), the bound of a wake is 2 minutes (WakeWatch)
    static final Duration INPUT_BOUND = Duration.ofMinutes(2);

    static RuleDecision of(final RuleState state, final Answered reading, final Duration offAfter,
                           final double standbyPower) {
        final RuleState judged = judged(state, reading);
        if (!judged.follows()) {
            return none(judged);
        }
        if (judged.phase() == RulePhase.SWITCHING_PLUG_OFF) {
            return plug(judged, reading, standbyPower);
        }
        if (!reading.at().isBefore(judged.offAt(offAfter))) {
            return new RuleDecision(RuleAction.OFF, judged.withPhase(RulePhase.SWITCHING_PLUG_OFF),
                judged.withPhase(RulePhase.IDLE));
        }
        return switch (judged.phase()) {
            case WAKING -> same(RuleAction.WAKE, judged.withPhase(RulePhase.SWITCHING_INPUT));
            case SWITCHING_INPUT -> input(judged, reading);
            default -> none(judged);
        };
    }

    /**
     * The belt certainly stands: the relay is on and the draw is in the standby band, below {@code standbyPower}. Not
     * working is not enough - a belt that starts or stops draws less than {@code working-power} for a few seconds.
     */
    static boolean standing(final boolean output, final Double power, final double standbyPower) {
        return output && power != null && power < standbyPower;
    }

    //the switch-on of the plug starts a rule (the switch on, the relay false before - never a first reading after a
    //start of the pod); the switch off ends one; a reading that sees the belt work moves its last sight
    private static RuleState judged(final RuleState state, final Answered reading) {
        final boolean switchedOn = Boolean.FALSE.equals(state.lastOutput()) && reading.output();
        final RuleState seen = state.withLastOutput(reading.output());
        if (!state.automation()) {
            return seen.withPhase(RulePhase.IDLE);
        }
        final RuleState started = switchedOn ? seen.startedAt(reading.at()) : seen;
        return started.follows() && reading.working() ? started.workingAt(reading.at()) : started;
    }

    //the television is off, the plug is next - the rule ends with this reading whatever it shows: the plug off already
    //(switched off by hand) needs nothing; the belt certainly standing switches it off; anything else - the belt works
    //again, a draw above standby - leaves it on
    private static RuleDecision plug(final RuleState judged, final Answered reading, final double standbyPower) {
        final RuleState ended = judged.withPhase(RulePhase.IDLE);
        if (!reading.output()) {
            return none(ended);
        }
        final boolean certainlyStanding = standing(reading.output(), reading.power(), standbyPower) && !reading.working();
        return same(certainlyStanding ? RuleAction.PLUG_OFF : RuleAction.KEEP_PLUG_ON, ended);
    }

    private static RuleDecision input(final RuleState judged, final Answered reading) {
        if (!reading.at().isBefore(judged.startedAt().plus(INPUT_BOUND))) {
            return same(RuleAction.GIVE_UP_INPUT, judged.withPhase(RulePhase.INPUT_FAILED));
        }
        return new RuleDecision(RuleAction.INPUT, judged.withPhase(RulePhase.FOLLOWING), judged);
    }

    private static RuleDecision none(final RuleState state) {
        return same(RuleAction.NONE, state);
    }

    private static RuleDecision same(final RuleAction action, final RuleState state) {
        return new RuleDecision(action, state, state);
    }

    enum RuleAction {
        NONE,
        //the plug was switched on: wake the television (a television already on takes the wake as nothing)
        WAKE,
        //switch the television to the input of the treadmill
        INPUT,
        //the television did not take the input within INPUT_BOUND - a WARN, nothing sent
        GIVE_UP_INPUT,
        //the belt has not worked for off-after: switch the television off - carried out (or off already), the plug is
        //next; failed, the rule ends
        OFF,
        //the television is off and the belt certainly stands: switch the plug off, after one more read of it
        PLUG_OFF,
        //the television is off, but the belt does not certainly stand: the plug is left on, nothing sent
        KEEP_PLUG_ON
    }
}

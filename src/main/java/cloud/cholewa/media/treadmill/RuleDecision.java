package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;

import java.time.Duration;

/**
 * What the television rule of the treadmill does with one reading of the plug that answered (HAS-538), without a
 * television or a database: the command to send and the state after it - {@code next} when the command was carried out,
 * {@code ifFailed} when it was not. Judged by the time of the reading, never by the clock alone: the same reading judged
 * again decides the same, and a plug that stops answering holds the rule where it is.
 *
 * @param action   the command of this reading
 * @param next     the state once the command was carried out
 * @param ifFailed the state when it failed - the input is sent again with the next reading; a wake or an off that
 *                 failed is not repeated
 */
record RuleDecision(RuleAction action, RuleState next, RuleState ifFailed) {

    //the input is sent until the television takes it, at most this long after the switch-on: the LG was on within 25 s of
    //the start of the wake in every test (HAS-532), the bound of a wake is 2 minutes (WakeWatch)
    static final Duration INPUT_BOUND = Duration.ofMinutes(2);

    static RuleDecision of(final RuleState state, final Answered reading, final Duration offAfter) {
        final RuleState judged = judged(state, reading);
        if (!judged.follows()) {
            return none(judged);
        }
        if (!reading.at().isBefore(judged.offAt(offAfter))) {
            return same(RuleAction.OFF, judged.withPhase(RulePhase.IDLE));
        }
        return switch (judged.phase()) {
            case WAKING -> same(RuleAction.WAKE, judged.withPhase(RulePhase.SWITCHING_INPUT));
            case SWITCHING_INPUT -> input(judged, reading);
            default -> none(judged);
        };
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
        //the belt has not worked for off-after: switch the television off
        OFF
    }
}

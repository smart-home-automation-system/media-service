package cloud.cholewa.media.treadmill;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * The state of the television rule of the treadmill (HAS-538), the one row of {@code treadmill_rule} (V3, V4).
 *
 * @param automation    the switch of the rule, on by default
 * @param lastOutput    the relay of the plug at the last reading that answered - {@code null} until the first one
 * @param phase         where the rule is
 * @param startedAt     the switch-on of the plug the rule follows - {@code null} while idle
 * @param lastWorkingAt the last reading that saw the belt work, or the switch-on when none since - {@code null} while
 *                      idle
 */
public record RuleState(
    boolean automation,
    Boolean lastOutput,
    RulePhase phase,
    LocalDateTime startedAt,
    LocalDateTime lastWorkingAt
) {

    //a rule in progress: a television follows the treadmill, or its plug is to be switched off after it
    boolean follows() {
        return phase != RulePhase.IDLE;
    }

    //when the television is switched off unless the belt works before - only while a television follows the treadmill,
    //not once it is off and the plug is next (HAS-584)
    LocalDateTime offAt(final Duration offAfter) {
        return follows() && phase != RulePhase.SWITCHING_PLUG_OFF ? lastWorkingAt.plus(offAfter) : null;
    }

    RuleState withLastOutput(final boolean output) {
        return new RuleState(automation, output, phase, startedAt, lastWorkingAt);
    }

    RuleState withPhase(final RulePhase next) {
        return next == RulePhase.IDLE
            ? new RuleState(automation, lastOutput, RulePhase.IDLE, null, null)
            : new RuleState(automation, lastOutput, next, startedAt, lastWorkingAt);
    }

    //the plug was switched on at this reading: a new rule, its off-after counted from the switch-on
    RuleState startedAt(final LocalDateTime at) {
        return new RuleState(automation, lastOutput, RulePhase.WAKING, at, at);
    }

    //a reading that saw the belt work; never moved back by a reading out of order
    RuleState workingAt(final LocalDateTime at) {
        return at.isAfter(lastWorkingAt) ? new RuleState(automation, lastOutput, phase, startedAt, at) : this;
    }
}

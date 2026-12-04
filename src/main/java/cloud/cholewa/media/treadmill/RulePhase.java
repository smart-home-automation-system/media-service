package cloud.cholewa.media.treadmill;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.Arrays;
import java.util.Locale;

/**
 * Where the television rule of the treadmill is (HAS-538). Stored by its name in lower case ({@code treadmill_rule.phase},
 * V3 and V4), answered by its value - wire contract for the dashboard.
 */
@Getter
@RequiredArgsConstructor
public enum RulePhase {

    //no television follows the treadmill
    IDLE("idle"),
    //the plug was switched on: the wake of the television is to be sent
    WAKING("waking"),
    //the wake went out: the input is sent until the television takes it, within RuleDecision.INPUT_BOUND
    SWITCHING_INPUT("switching input"),
    //the television took the input; it is switched off once the belt has not worked for off-after
    FOLLOWING("following"),
    //the television did not take the input in time - it is switched off all the same
    INPUT_FAILED("input failed"),
    //the television is off (HAS-584, V4): the next pass switches the plug of the treadmill off, if its belt certainly stands
    SWITCHING_PLUG_OFF("switching plug off");

    @JsonValue
    private final String value;

    String stored() {
        return name().toLowerCase(Locale.ROOT);
    }

    static RulePhase ofStored(final String stored) {
        return Arrays.stream(values())
            .filter(phase -> phase.stored().equals(stored))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Unknown phase of the treadmill rule: " + stored));
    }
}

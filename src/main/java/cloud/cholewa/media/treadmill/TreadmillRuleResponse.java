package cloud.cholewa.media.treadmill;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * The television rule of the treadmill and its switch (HAS-538), {@code rule} of {@code GET /treadmill} and the answer of
 * {@code PUT /treadmill/automation}. {@code since} only while the rule is in progress, {@code offAt} only while a
 * television follows the treadmill - left out once the television is off and the plug is next (HAS-584).
 *
 * @param automation the switch of the rule
 * @param phase      where the rule is - {@code idle}, {@code waking}, {@code switching input}, {@code following},
 *                   {@code input failed}, {@code switching plug off}
 * @param since      the switch-on of the plug the rule follows (the local time of the house)
 * @param offAt      when the television is switched off unless the belt works before - judged by the readings of the
 *                   plug, so a plug that stops answering holds it back
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TreadmillRuleResponse(
    boolean automation,
    RulePhase phase,
    LocalDateTime since,
    LocalDateTime offAt
) {

    static TreadmillRuleResponse of(final RuleState state, final Duration offAfter) {
        return new TreadmillRuleResponse(state.automation(), state.phase(), state.startedAt(), state.offAt(offAfter));
    }
}

package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/**
 * {@code GET /treadmill} (HAS-540): the latest reading of the plug, today's use and the television rule (HAS-538). A field
 * that is not known is left out, never sent as off: {@code powered}, {@code working}, {@code power} and {@code readAt}
 * only while the latest reading answered (none yet after a start, or the plug not answering); {@code since} only while a
 * session lasts.
 *
 * @param powered      the relay of the plug is on
 * @param working      the belt works - the draw at or above media.treadmill.working-power
 * @param power        the draw of the plug (W)
 * @param readAt       when the latest reading came (the local time of the house)
 * @param since        the start of the session in progress
 * @param todaySeconds the seconds of the sessions that started today, the one in progress up to its last sight - a
 *                     session belongs to the day it started on, so one that crossed midnight is not counted today
 * @param rule         the television rule and its switch
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TreadmillStatusResponse(
    Boolean powered,
    Boolean working,
    Double power,
    LocalDateTime readAt,
    LocalDateTime since,
    long todaySeconds,
    TreadmillRuleResponse rule
) {

    static TreadmillStatusResponse of(final PlugReading latest, final LocalDateTime since, final long todaySeconds,
                                      final TreadmillRuleResponse rule) {
        if (latest instanceof Answered answered) {
            return new TreadmillStatusResponse(answered.output(), answered.working(), answered.power(), answered.at(),
                since, todaySeconds, rule);
        }
        return new TreadmillStatusResponse(null, null, null, null, since, todaySeconds, rule);
    }
}

package cloud.cholewa.media.tracking;

import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Locale;

/**
 * One television of {@code GET /televisions} (HAS-535), in the order of {@code media.televisions[]}. A television has no
 * name of its own - the dashboard titles it by its vendor and its room. What is not known is left out, never sent as off:
 * {@code state}, {@code since} and {@code input} before the first reading that answered and while the latest one is older
 * than the gap of the sessions (5 minutes - the television is not read, or reads FAILED, as a Samsung without power);
 * {@code checkedAt} before the first reading that answered.
 *
 * @param vendor       {@code lg} or {@code samsung}
 * @param state        {@code on} or {@code off}
 * @param since        since when the television is in that state - while on the start of the session in progress (a
 *                     gap in the readings starts a new one), while off the reading that saw the change
 * @param checkedAt    the latest reading that answered (the local time of the house)
 * @param input        while on, the input the latest reading gave ({@code HDMI_2}, the id of an application) - the LG
 *                     gives it, the Samsung never; not known for up to 30 s after a start of the service
 * @param todaySeconds the time the television was on today, from midnight, a session that has not ended counted up to
 *                     its last sight
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TelevisionResponse(
    int id,
    String vendor,
    RoomName room,
    String state,
    LocalDateTime since,
    LocalDateTime checkedAt,
    String input,
    long todaySeconds
) {

    static TelevisionResponse of(final Television television, final StoredState stored, final String input,
                                 final long todaySeconds, final LocalDateTime now, final Duration gap) {
        final String vendor = television.vendor().name().toLowerCase(Locale.ROOT);
        if (stored == null) {
            return new TelevisionResponse(television.id(), vendor, television.room(), null, null, null, null, todaySeconds);
        }
        if (stored.lastCheckedAt().plus(gap).isBefore(now)) {
            return new TelevisionResponse(television.id(), vendor, television.room(), null, null, stored.lastCheckedAt(),
                null, todaySeconds);
        }
        return new TelevisionResponse(television.id(), vendor, television.room(), stored.powered() ? "on" : "off",
            since(stored), stored.lastCheckedAt(), stored.powered() ? input : null, todaySeconds);
    }

    //while on, the start of the session in progress - a gap in the readings starts a new one without a change of the
    //state, so changed_at would tell the television on through the gap
    private static LocalDateTime since(final StoredState stored) {
        return stored.powered() && stored.sessionStartedAt() != null ? stored.sessionStartedAt() : stored.changedAt();
    }
}

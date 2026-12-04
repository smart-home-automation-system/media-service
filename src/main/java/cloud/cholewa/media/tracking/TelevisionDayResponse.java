package cloud.cholewa.media.tracking;

import java.time.LocalDate;

/**
 * One day of {@code GET /televisions/{id}/days} (HAS-535) - every day of the period, a day without use included. The
 * time of a session is split at midnight, so a session across midnight counts on both days.
 *
 * @param sessions the sessions with time on that day
 * @param seconds  the time the television was on that day, a session that has not ended counted up to its last sight
 */
public record TelevisionDayResponse(LocalDate date, int sessions, long seconds) {
}

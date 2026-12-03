package cloud.cholewa.media.treadmill;

import java.time.LocalDate;

/**
 * One day of {@code GET /treadmill/days} (HAS-540) - every day of the period, a day without a session included. A session
 * belongs to the day it started on.
 *
 * @param sessions the sessions that started that day
 * @param seconds  their seconds
 * @param energyWh their energy (Wh, one decimal)
 */
public record TreadmillDayResponse(LocalDate date, int sessions, long seconds, double energyWh) {
}

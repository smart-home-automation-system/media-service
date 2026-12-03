package cloud.cholewa.media.treadmill;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/**
 * One session of {@code GET /treadmill/sessions} (HAS-540).
 *
 * @param startedAt the first reading that saw the belt work (the local time of the house)
 * @param endedAt   the last reading that saw it work; left out while the session lasts
 * @param seconds   from the start to the end, or to the last sight while it lasts - its pauses included
 * @param energyWh  what the plug counted during the session (Wh, one decimal)
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TreadmillSessionResponse(long id, LocalDateTime startedAt, LocalDateTime endedAt, long seconds,
                                       double energyWh) {
}

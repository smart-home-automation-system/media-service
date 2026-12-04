package cloud.cholewa.media.tracking;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;

/**
 * One session of {@code GET /televisions/{id}/sessions} (HAS-535).
 *
 * @param startedAt the first reading that saw the television on (the local time of the house)
 * @param endedAt   the reading that saw it off, or its last sight when the readings stopped; left out while it lasts
 * @param seconds   from the start to the end, or to the last sight while it lasts - the whole session, also the part
 *                  outside the period asked for
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TelevisionSessionResponse(long id, LocalDateTime startedAt, LocalDateTime endedAt, long seconds) {
}

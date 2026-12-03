package cloud.cholewa.media.treadmill;

import java.time.LocalDateTime;

//A stored session of the treadmill (HAS-540) as the reads of a period take it; endedAt is null while it lasts
public record TreadmillSession(long id, LocalDateTime startedAt, LocalDateTime lastSeenAt, LocalDateTime endedAt,
                               double energyWh) {
}

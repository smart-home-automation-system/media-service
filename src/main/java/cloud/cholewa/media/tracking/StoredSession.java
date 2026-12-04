package cloud.cholewa.media.tracking;

import java.time.LocalDateTime;

//A stored session of a television as the reads of a period take it (HAS-535); endedAt is null while it is open, seconds
//its whole length up to its end or its last sight, computed in SQL
public record StoredSession(long id, LocalDateTime startedAt, LocalDateTime lastSeenAt, LocalDateTime endedAt,
                            long seconds) {
}

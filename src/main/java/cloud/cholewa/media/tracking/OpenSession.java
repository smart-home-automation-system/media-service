package cloud.cholewa.media.tracking;

import java.time.LocalDateTime;

//The session of a television that has not ended (HAS-534): its row and the last reading that saw the television on
public record OpenSession(long id, LocalDateTime lastSeenAt) {
}

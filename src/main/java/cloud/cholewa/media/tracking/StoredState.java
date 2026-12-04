package cloud.cholewa.media.tracking;

import java.time.LocalDateTime;

//The row of television_state as the reads take it (HAS-535): the latest stored state, since when, the latest reading that
//answered, and the start of the open session if one is - the local time of the house. A gap in the readings splits a
//session without a change of the state, so while on the session tells since when better than changedAt
public record StoredState(boolean powered, LocalDateTime changedAt, LocalDateTime lastCheckedAt,
                          LocalDateTime sessionStartedAt) {
}

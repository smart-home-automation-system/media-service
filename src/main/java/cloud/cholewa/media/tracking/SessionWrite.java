package cloud.cholewa.media.tracking;

import java.time.LocalDateTime;

/**
 * One write to the sessions of a television (HAS-534), decided by {@link TelevisionSessions} from a reading and written by
 * {@link TelevisionStateRepository} - the decision kept apart from the database, so it is tested without one.
 */
public sealed interface SessionWrite {

    //a session of the television starts at the reading that saw it on
    record Start(int televisionId, LocalDateTime at) implements SessionWrite {
    }

    //the open session was seen on again
    record Seen(long sessionId, LocalDateTime at) implements SessionWrite {
    }

    //the open session ends: at the reading that saw the television off, or at its last sight after a gap in the readings
    record End(long sessionId, LocalDateTime at) implements SessionWrite {
    }
}

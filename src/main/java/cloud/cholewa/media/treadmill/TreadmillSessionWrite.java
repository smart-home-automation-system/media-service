package cloud.cholewa.media.treadmill;

import java.time.LocalDateTime;

/**
 * One write to the sessions of the treadmill (HAS-540), decided by {@link TreadmillSessions} from a reading and written by
 * {@link TreadmillSessionRepository} - the decision kept apart from the database, so it is tested without one.
 */
public sealed interface TreadmillSessionWrite {

    //a session starts at the reading that saw the belt work, with the energy counter of the plug then
    record Start(LocalDateTime at, double energyTotal) implements TreadmillSessionWrite {
    }

    //the belt of the open session was seen working again: its last sight, the energy added since and the counter now
    record Seen(long sessionId, LocalDateTime at, double energyAdded, double energyTotal) implements TreadmillSessionWrite {
    }

    //the open session ends at its last sight - after a pause or a gap in the readings longer than the bound
    record End(long sessionId, LocalDateTime at) implements TreadmillSessionWrite {
    }
}

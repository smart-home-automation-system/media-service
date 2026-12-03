package cloud.cholewa.media.tracking;

import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Seen;
import cloud.cholewa.media.tracking.SessionWrite.Start;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * What a reading that answered does to the sessions of a television (HAS-534). On starts a session or moves the last sight
 * of the open one; off ends the open session at that reading. A gap of more than {@link #GAP} since the last sight - the
 * pod was down, or the readings failed - ends the open session at its last sight, since nobody knows what happened in
 * between; a television on after the gap starts a new one. A failed reading never comes here: it changes nothing.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TelevisionSessions {

    static final Duration GAP = Duration.ofMinutes(5);

    //no session is open
    public static List<SessionWrite> withoutSession(final int televisionId, final boolean powered,
                                                    final LocalDateTime at) {
        return powered ? List.of(new Start(televisionId, at)) : List.of();
    }

    //a session is open
    public static List<SessionWrite> withSession(final int televisionId, final OpenSession open, final boolean powered,
                                                 final LocalDateTime at) {
        if (open.lastSeenAt().plus(GAP).isBefore(at)) {
            final End end = new End(open.id(), open.lastSeenAt());
            return powered ? List.of(end, new Start(televisionId, at)) : List.of(end);
        }
        return powered ? List.of(new Seen(open.id(), at)) : List.of(new End(open.id(), at));
    }
}

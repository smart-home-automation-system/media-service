package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Seen;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.util.List;

/**
 * What a reading of the plug that answered does to the sessions of the treadmill (HAS-540). The belt working starts a
 * session, or moves the last sight of the open one and adds the energy the plug counted since. The belt not working
 * (stopped, or the plug switched off) writes nothing: a pause up to the bound does not split a session. The first reading
 * more than the bound after the last sight - after a longer pause, or after a gap in the readings (the pod was down, the
 * plug did not answer) - ends the open session at its last sight, since nothing is known of the time in between; a belt
 * working then starts a new one. A failed reading never comes here: it changes nothing.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class TreadmillSessions {

    //no session is open
    public static List<TreadmillSessionWrite> withoutSession(final Answered reading) {
        return reading.working() ? List.of(new Start(reading.at(), reading.energyTotal())) : List.of();
    }

    //a session is open
    public static List<TreadmillSessionWrite> withSession(final OpenTreadmillSession open, final Answered reading,
                                                          final Duration pause) {
        if (open.lastSeenAt().plus(pause).isBefore(reading.at())) {
            final End end = new End(open.id(), open.lastSeenAt());
            return reading.working() ? List.of(end, new Start(reading.at(), reading.energyTotal())) : List.of(end);
        }
        return reading.working()
            ? List.of(new Seen(open.id(), reading.at(), added(open.lastEnergyTotal(), reading.energyTotal()),
                reading.energyTotal()))
            : List.of();
    }

    //a counter that went back - the plug restarted - adds nothing for this step
    private static double added(final double before, final double now) {
        return now >= before ? now - before : 0;
    }
}

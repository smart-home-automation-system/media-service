package cloud.cholewa.media.television;

import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.television.TelevisionReading.TelevisionState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

//A wake confirmed by the next readings (HAS-537): a television woken is expected on within WAKE_BOUND - the burst of the
//master takes 10 s, the LG was on within 25 s of its start in every test (HAS-532), and the tracker reads it every 30 s.
//The first reading on after the wake is an INFO with the time it took; a reading off after the bound is a
//WARN, once. Instants, not the local time of the house: a wake across the change of the clocks keeps its true span.
//Kept in memory only: a restart forgets a wake on its way
@Slf4j
@Component
public class WakeWatch {

    static final Duration WAKE_BOUND = Duration.ofMinutes(2);

    //the time of the wake of each television still waited for, by its id
    private final Map<Integer, Instant> woken = new ConcurrentHashMap<>();

    //the wake went out (amx-service answered); a second wake meanwhile starts the wait again
    public void woken(final Television television, final Instant at) {
        woken.put(television.id(), at);
    }

    //a reading of the tracker: on ends the wait, off past the bound is the WARN, and a FAILED reading (reached, not
    //read - a WARN of the client already) leaves the wait as it is - the television may be on all the same
    public void read(final Television television, final TelevisionReading reading, final Instant at) {
        final Instant wokenAt = woken.get(television.id());
        if (wokenAt == null) {
            return;
        }
        if (reading.state() == TelevisionState.ON) {
            if (woken.remove(television.id(), wokenAt)) {
                log.info("{} is on, {} s after the wake", television, Duration.between(wokenAt, at).toSeconds());
            }
        } else if (reading.state() == TelevisionState.OFF && at.isAfter(wokenAt.plus(WAKE_BOUND))
            && woken.remove(television.id(), wokenAt)) {
            log.warn("{} did not come up within {} of the wake ({} s ago)", television, WAKE_BOUND,
                Duration.between(wokenAt, at).toSeconds());
        }
    }
}

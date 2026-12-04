package cloud.cholewa.media.tracking;

import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.television.TelevisionReading;
import cloud.cholewa.media.television.TelevisionReading.TelevisionState;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

//The input of each television as its latest reading that answered gave it (HAS-535) - the one thing of a reading that is
//not stored, answered by GET /televisions. Kept in memory only: empty after a start until the first reading on; an off
//reading, or one on without an input (the Samsung gives none), forgets it; a FAILED reading changes nothing
@Component
public class TelevisionInputs {

    private final Map<Integer, String> inputs = new ConcurrentHashMap<>();

    public void read(final Television television, final TelevisionReading reading) {
        if (reading.state() == TelevisionState.FAILED) {
            return;
        }
        if (reading.state() == TelevisionState.ON && reading.input() != null) {
            inputs.put(television.id(), reading.input());
        } else {
            inputs.remove(television.id());
        }
    }

    public Optional<String> input(final int televisionId) {
        return Optional.ofNullable(inputs.get(televisionId));
    }
}

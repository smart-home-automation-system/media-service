package cloud.cholewa.media.treadmill;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The latest reading of the plug of the treadmill (HAS-540), answered or failed, as {@link TreadmillTracker} took it every
 * 10 s - in memory only, empty until the first reading after a start. For the status of the treadmill and for the
 * television rule of HAS-538, which follows the plug without reading it again.
 */
@Component
public class TreadmillPlug {

    private final AtomicReference<PlugReading> latest = new AtomicReference<>();

    public Optional<PlugReading> latest() {
        return Optional.ofNullable(latest.get());
    }

    void update(final PlugReading reading) {
        latest.set(reading);
    }
}

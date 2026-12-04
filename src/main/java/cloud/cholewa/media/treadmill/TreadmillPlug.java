package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.PlugReading.Answered;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The latest reading of the plug of the treadmill (HAS-540), answered or failed, as {@link TreadmillTracker} took it every
 * 10 s - in memory only, empty until the first reading after a start. For the status of the treadmill and for the
 * television rule of HAS-538, which follows the plug without reading it again. It also keeps when a reading last saw the
 * belt work (HAS-584) - every reading of the tracker, not only the ones a pass of the rule met - for the rule that
 * switches the plug off: empty until a reading sees the belt work after a start.
 */
@Component
public class TreadmillPlug {

    private final AtomicReference<PlugReading> latest = new AtomicReference<>();
    private final AtomicReference<LocalDateTime> lastWorkingAt = new AtomicReference<>();

    public Optional<PlugReading> latest() {
        return Optional.ofNullable(latest.get());
    }

    Optional<LocalDateTime> lastWorkingAt() {
        return Optional.ofNullable(lastWorkingAt.get());
    }

    void update(final PlugReading reading) {
        latest.set(reading);
        if (reading instanceof Answered answered && answered.working()) {
            lastWorkingAt.set(answered.at());
        }
    }
}

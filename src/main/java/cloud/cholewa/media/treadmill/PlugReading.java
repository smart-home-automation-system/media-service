package cloud.cholewa.media.treadmill;

import java.time.LocalDateTime;

/**
 * One reading of the plug of the treadmill (HAS-540) - kept by {@link TreadmillPlug} for whoever follows the treadmill
 * (the television rule of HAS-538). {@code at} is the local time of the house when the reading came.
 */
public sealed interface PlugReading {

    LocalDateTime at();

    /**
     * The plug answered. {@code output} - its relay is on; {@code power} - its draw (W, {@code apower});
     * {@code energyTotal} - its energy counter (Wh, {@code aenergy.total}); {@code working} - the relay is on and the draw
     * at or above {@code media.treadmill.working-power}: the belt works.
     */
    record Answered(LocalDateTime at, boolean output, double power, double energyTotal, boolean working)
        implements PlugReading {
    }

    //the plug did not answer, or not with a whole status - not known, never off
    record Failed(LocalDateTime at) implements PlugReading {
    }
}

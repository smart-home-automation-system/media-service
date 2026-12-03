package cloud.cholewa.media.treadmill;

import java.time.LocalDateTime;

//The session of the treadmill that has not ended (HAS-540): its row, its start, the last reading that saw the belt work
//and the energy counter of the plug at that reading
public record OpenTreadmillSession(long id, LocalDateTime startedAt, LocalDateTime lastSeenAt, double lastEnergyTotal) {
}

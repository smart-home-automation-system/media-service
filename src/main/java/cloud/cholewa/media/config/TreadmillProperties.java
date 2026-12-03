package cloud.cholewa.media.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

/**
 * The treadmill of the bedroom (HAS-540), read from its Shelly plug (TREADMILL, a Plug S Gen3). {@code address} - the host
 * of the plug on the LAN, from the manifest of deployment-tools; no default and never in this public repository.
 * {@code workingPower} - the draw (W) at and above which the belt works: the plug draws 3.8 - 4.6 W with the belt stopped
 * and 34 - 47 W at its slowest speed (the session sampled in HAS-532), so 20 W. {@code pause} - a pause of the belt (or a
 * gap in the readings) up to this long does not split a session (a bare number is seconds, 30 s - 30 min); the pauses of
 * the sampled session were about 75 s, so 3 minutes (owner, 2026-12-03).
 */
@Validated
@ConfigurationProperties("media.treadmill")
public record TreadmillProperties(
    @NotBlank String address,
    @DecimalMin("1.0") @DecimalMax("200.0") double workingPower,
    @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(seconds = 30) @DurationMax(minutes = 30) Duration pause
) {
}

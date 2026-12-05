package cloud.cholewa.media.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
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
 * <p>
 * The television rule (HAS-538): {@code television} - the id in {@code media.televisions[]} of the television that
 * follows the treadmill, an {@code lg} (the Samsung is never part of the rule - checked at the start); {@code input} - the
 * input it is switched to, as the LG names it ({@code HDMI_2}, owner 2026-12-03); {@code offAfter} - the television is
 * switched off once the belt has not worked for this long without a break, counted from the switch-on of the plug too (a
 * bare number is seconds, 1 - 60 min; 5 minutes, owner 2026-12-04 - 10 minutes before HAS-584).
 * <p>
 * The plug after the television (HAS-584): {@code standbyPower} - the draw (W) below which the belt certainly stands; the
 * rule switches the plug off only below it. A reading below {@code workingPower} does not prove it: a belt that starts or
 * stops draws 12 - 55 W for a few seconds, the plug with the belt stopped 3.8 - 4.6 W (HAS-532), so 8 W. It must be below
 * {@code workingPower} - checked at the start.
 * <p>
 * The failed readings (HAS-582): {@code failuresBeforeWarn} - how many readings of the plug in a row must fail before
 * the tracker warns, at least 1; about 10 single readings a night fail and the next one answers, so 3 (30 s without the
 * plug). A failure below it is DEBUG.
 */
@Validated
@ConfigurationProperties("media.treadmill")
public record TreadmillProperties(
    @NotBlank String address,
    @DecimalMin("1.0") @DecimalMax("200.0") double workingPower,
    @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(seconds = 30) @DurationMax(minutes = 30) Duration pause,
    @Positive int television,
    @NotNull @Pattern(regexp = "[A-Z]{2,8}_\\d{1,2}") String input,
    @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(minutes = 1) @DurationMax(minutes = 60) Duration offAfter,
    @DecimalMin("1.0") @DecimalMax("200.0") double standbyPower,
    @Min(1) int failuresBeforeWarn
) {
}

package cloud.cholewa.media.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The amplifiers of the house that are switched on and off (HAS-579), {@code media.amplifiers[]} - a list, not the device
 * registry, beside the unlock of the Harman Kardon ({@code media.amplifier}, which gets no power control - owner,
 * 2026-12-05).
 */
@Validated
@ConfigurationProperties("media")
public record AmplifiersProperties(
    @NotEmpty List<@Valid Amplifier> amplifiers
) {

    /**
     * One amplifier. {@code address} - its host on the LAN with an optional port (the telnet port 23 of a Denon when none
     * is given), from the manifest of deployment-tools; no default and never in this public repository. {@code timeout} -
     * how long a reading or a command waits for the connection and, once connected, for the answer (a bare number is
     * seconds, 2 - 30 s: a command asks the state after {@link #QUERY_AFTER} when it was not answered yet); the Denon
     * answered within a few milliseconds on 2026-12-05 and 2026-12-07.
     */
    public record Amplifier(
        @Positive int id,
        @NotNull AmplifierVendor vendor,
        @NotBlank String address,
        @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(seconds = 2) @DurationMax(seconds = 30) Duration timeout
    ) {

        /**
         * How long after a command its state is asked, when the command was not answered by then.
         */
        public static final Duration QUERY_AFTER = Duration.ofSeconds(1);
    }

    //a Denon is read and switched over its telnet control protocol (HAS-576, HAS-579)
    public enum AmplifierVendor {
        DENON
    }
}

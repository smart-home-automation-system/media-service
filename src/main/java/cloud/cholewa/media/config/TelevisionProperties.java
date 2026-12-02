package cloud.cholewa.media.config;

import cloud.cholewa.home.model.RoomName;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The televisions of the house (epic HAS-531), {@code media.televisions[]} - a list, not the device registry. A television
 * is told apart by its vendor and its room and has no name of its own (owner, 2026-11-28).
 */
@Validated
@ConfigurationProperties("media")
public record TelevisionProperties(
    @NotEmpty List<@Valid Television> televisions
) {

    /**
     * One television. {@code address} - its host on the LAN with an optional port (the SSAP port 3001 of an LG when none
     * is given), from the manifest of deployment-tools; no default and never in this public repository.
     * {@code fingerprint} - the SHA-256 of its self-signed certificate (hex, colons allowed), pinned instead of a chain of
     * trust. {@code clientKey} - the key the LG handed out at its pairing, from the secret {@code media} (key
     * {@code television-client-key}); never logged. {@code timeout} - how long one reading waits, the connection
     * included (a bare number is seconds, 1 - 30 s); a session took about 0.3 s on 2026-12-01.
     */
    public record Television(
        @Positive int id,
        @NotNull TelevisionVendor vendor,
        @NotNull RoomName room,
        @NotBlank String address,
        @Pattern(regexp = "([0-9A-Fa-f]{2}:?){31}[0-9A-Fa-f]{2}") String fingerprint,
        String clientKey,
        @NotNull @DurationUnit(ChronoUnit.SECONDS) @DurationMin(seconds = 1) @DurationMax(seconds = 30) Duration timeout
    ) {

        //an LG is reached over TLS pinned by its certificate and registers with its client key
        @AssertTrue(message = "an lg television needs its fingerprint and its client-key")
        public boolean isReachable() {
            return vendor != TelevisionVendor.LG || StringUtils.hasText(fingerprint) && StringUtils.hasText(clientKey);
        }

        //the client key is a secret: never in a log line or an error message
        @Override
        public String toString() {
            return "Television[id=" + id + ", vendor=" + vendor + ", room=" + room + ", address=" + address + "]";
        }
    }

    public enum TelevisionVendor {
        LG
    }
}

package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Locale;

/**
 * One amplifier of {@code GET /amplifiers} (HAS-579), in the order of {@code media.amplifiers[]}, read when asked. An
 * amplifier has no name of its own - the dashboard titles it by its vendor.
 *
 * @param vendor {@code denon}
 * @param state  {@code on} or {@code off} (standby); left out when it is not known - the amplifier not reached or not
 *               answering in time - never sent as off
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AmplifierResponse(
    int id,
    String vendor,
    String state
) {

    static AmplifierResponse of(final Amplifier amplifier, final AmplifierPower power) {
        return new AmplifierResponse(amplifier.id(), amplifier.vendor().name().toLowerCase(Locale.ROOT),
            power == null ? null : power.name().toLowerCase(Locale.ROOT));
    }
}

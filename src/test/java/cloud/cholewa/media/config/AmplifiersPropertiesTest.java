package cloud.cholewa.media.config;

import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.config.AmplifiersProperties.AmplifierVendor;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-579: an amplifier of the list - its vendor, its address never blank, a timeout of bare seconds between 2 and 30 s
//(a command asks the state after 1 s)
class AmplifiersPropertiesTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static AmplifiersProperties bind(final String address, final String timeout) {
        return new Binder(new MapConfigurationPropertySource(Map.of(
            "media.amplifiers[0].id", "1",
            "media.amplifiers[0].vendor", "denon",
            "media.amplifiers[0].address", address,
            "media.amplifiers[0].timeout", timeout)))
            .bind("media", AmplifiersProperties.class).get();
    }

    @Test
    void should_bind_a_denon_with_a_bare_number_as_seconds() {
        assertThat(bind("receiver", "5").amplifiers())
            .containsExactly(new Amplifier(1, AmplifierVendor.DENON, "receiver", Duration.ofSeconds(5)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2", "30", "PT5S"})
    void should_take_the_bounds(final String timeout) {
        assertThat(validator.validate(bind("receiver", timeout))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "31", "1500ms"})
    void should_refuse_a_timeout_outside_the_bounds(final String timeout) {
        assertThat(validator.validate(bind("receiver", timeout))).isNotEmpty();
    }

    @Test
    void should_refuse_a_blank_address() {
        assertThat(validator.validate(bind(" ", "5"))).isNotEmpty();
    }

    //a command asks the state after QUERY_AFTER - a timeout no longer than it is refused, so the query always comes first
    @Test
    void should_refuse_a_timeout_that_would_not_wait_for_the_query() {
        assertThat(validator.validate(bind("receiver", String.valueOf(Amplifier.QUERY_AFTER.toSeconds())))).isNotEmpty();
    }
}

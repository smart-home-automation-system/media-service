package cloud.cholewa.media.config;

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
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-540: the treadmill needs the address of its plug; the working draw lies between 1 and 200 W; the pause is a bare
//number of seconds, never milliseconds, between 30 s and 30 min
class TreadmillPropertiesTest {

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

    private static TreadmillProperties bind(final Map<String, String> overrides) {
        final Map<String, String> properties = new HashMap<>(Map.of(
            "media.treadmill.address", "192.0.2.36",
            "media.treadmill.working-power", "20",
            "media.treadmill.pause", "PT3M"));
        properties.putAll(overrides);
        return new Binder(new MapConfigurationPropertySource(properties))
            .bind("media.treadmill", TreadmillProperties.class).get();
    }

    @Test
    void should_bind_the_treadmill() {
        assertThat(bind(Map.of())).isEqualTo(new TreadmillProperties("192.0.2.36", 20.0, Duration.ofMinutes(3)));
        assertThat(validator.validate(bind(Map.of()))).isEmpty();
    }

    @Test
    void should_take_a_bare_number_of_the_pause_as_seconds() {
        assertThat(bind(Map.of("media.treadmill.pause", "180")).pause()).isEqualTo(Duration.ofMinutes(3));
    }

    @ParameterizedTest
    @ValueSource(strings = {"30", "1800", "PT10M"})
    void should_take_the_bounds_of_the_pause(final String pause) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.pause", pause)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"29", "1801", "500ms"})
    void should_refuse_a_pause_outside_the_bounds(final String pause) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.pause", pause)))).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5", "200.1"})
    void should_refuse_a_working_draw_outside_the_bounds(final String power) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.working-power", power)))).isNotEmpty();
    }

    @Test
    void should_refuse_a_treadmill_without_the_address_of_its_plug() {
        assertThat(validator.validate(bind(Map.of("media.treadmill.address", " ")))).isNotEmpty();
    }
}

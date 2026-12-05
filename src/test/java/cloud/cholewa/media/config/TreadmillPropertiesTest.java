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
//number of seconds, never milliseconds, between 30 s and 30 min; the television rule of HAS-538; the standby draw of
//HAS-584, below which the belt certainly stands; the failed readings before a WARN of HAS-582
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
            "media.treadmill.standby-power", "8",
            "media.treadmill.address", "192.0.2.36",
            "media.treadmill.working-power", "20",
            "media.treadmill.pause", "PT3M",
            "media.treadmill.television", "1",
            "media.treadmill.input", "HDMI_2",
            "media.treadmill.off-after", "PT5M",
            "media.treadmill.failures-before-warn", "3"));
        properties.putAll(overrides);
        return new Binder(new MapConfigurationPropertySource(properties))
            .bind("media.treadmill", TreadmillProperties.class).get();
    }

    @Test
    void should_bind_the_treadmill() {
        assertThat(bind(Map.of())).isEqualTo(
            new TreadmillProperties("192.0.2.36", 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), 8.0, 3));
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

    //HAS-538: the off-after of the television rule is a bare number of seconds, between 1 and 60 minutes
    @Test
    void should_take_a_bare_number_of_the_off_after_as_seconds() {
        assertThat(bind(Map.of("media.treadmill.off-after", "600")).offAfter()).isEqualTo(Duration.ofMinutes(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"60", "3600", "PT10M"})
    void should_take_the_bounds_of_the_off_after(final String offAfter) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.off-after", offAfter)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"59", "3601", "500ms"})
    void should_refuse_an_off_after_outside_the_bounds(final String offAfter) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.off-after", offAfter)))).isNotEmpty();
    }

    //HAS-584: the standby draw lies between 1 and 200 W, like the working one; that it is below the working one is
    //checked by the rule at the start (TreadmillRuleTest)
    @ParameterizedTest
    @ValueSource(strings = {"1", "8", "200"})
    void should_take_the_bounds_of_the_standby_draw(final String power) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.standby-power", power)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.9", "200.1"})
    void should_refuse_a_standby_draw_outside_the_bounds(final String power) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.standby-power", power)))).isNotEmpty();
    }

    //HAS-582: the tracker warns once this many readings in a row failed - at least one
    @ParameterizedTest
    @ValueSource(strings = {"1", "3", "100"})
    void should_take_a_number_of_failed_readings_before_a_warn_of_at_least_one(final String failures) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.failures-before-warn", failures)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1"})
    void should_refuse_a_number_of_failed_readings_before_a_warn_below_one(final String failures) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.failures-before-warn", failures)))).isNotEmpty();
    }

    //the input as the LG names it; the television an id of the list
    @ParameterizedTest
    @ValueSource(strings = {"hdmi_2", "HDMI2", "HDMI_123", " "})
    void should_refuse_an_input_the_television_does_not_name(final String input) {
        assertThat(validator.validate(bind(Map.of("media.treadmill.input", input)))).isNotEmpty();
    }

    @Test
    void should_refuse_a_television_that_is_no_id() {
        assertThat(validator.validate(bind(Map.of("media.treadmill.television", "0")))).isNotEmpty();
    }
}

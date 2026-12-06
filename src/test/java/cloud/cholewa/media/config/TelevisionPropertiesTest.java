package cloud.cholewa.media.config;

import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

//HAS-533: the televisions are a list of validated records; an LG needs its fingerprint and its client key; the timeout
//is a bare number of seconds, never milliseconds, between 1 and 30 s
class TelevisionPropertiesTest {

    private static final String FINGERPRINT =
        "C5:BB:30:41:3D:DF:FC:8F:FC:62:68:AD:22:77:9E:5A:4B:02:25:A4:34:38:D5:94:31:60:C6:40:0C:97:7F:4F";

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

    private static TelevisionProperties bind(final Map<String, String> overrides) {
        final Map<String, String> properties = new HashMap<>(Map.of(
            "media.televisions[0].id", "1",
            "media.televisions[0].vendor", "lg",
            "media.televisions[0].room", "bedroom",
            "media.televisions[0].address", "192.0.2.1",
            "media.televisions[0].fingerprint", FINGERPRINT,
            "media.televisions[0].client-key", "key",
            "media.televisions[0].timeout", "5"));
        properties.putAll(overrides);
        return new Binder(new MapConfigurationPropertySource(properties))
            .bind("media", TelevisionProperties.class).get();
    }

    @Test
    void should_bind_the_lg_of_the_bedroom() {
        assertThat(bind(Map.of()).televisions()).containsExactly(new Television(
            1, TelevisionVendor.LG, RoomName.BEDROOM, "192.0.2.1", FINGERPRINT, "key", null, Duration.ofSeconds(5)));
        assertThat(validator.validate(bind(Map.of()))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "30", "PT5S"})
    void should_take_the_bounds_of_the_timeout(final String timeout) {
        assertThat(validator.validate(bind(Map.of("media.televisions[0].timeout", timeout)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "31", "500ms"})
    void should_refuse_a_timeout_outside_the_bounds(final String timeout) {
        assertThat(validator.validate(bind(Map.of("media.televisions[0].timeout", timeout)))).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"media.televisions[0].fingerprint", "media.televisions[0].client-key",
        "media.televisions[0].address"})
    void should_refuse_an_lg_without_what_reaches_it(final String property) {
        assertThat(validator.validate(bind(Map.of(property, " ")))).isNotEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"C5BB30413DDFFC8FFC6268AD22779E5A4B0225A43438D5943160C6400C977F4F",
        "c5:bb:30:41:3d:df:fc:8f:fc:62:68:ad:22:77:9e:5a:4b:02:25:a4:34:38:d5:94:31:60:c6:40:0c:97:7f:4f"})
    void should_take_a_fingerprint_with_or_without_colons(final String fingerprint) {
        assertThat(validator.validate(bind(Map.of("media.televisions[0].fingerprint", fingerprint)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"C5:BB", "sha256:C5BB30413DDFFC8FFC6268AD22779E5A4B0225A43438D5943160C6400C977F4F"})
    void should_refuse_a_fingerprint_that_is_not_sha_256(final String fingerprint) {
        assertThat(validator.validate(bind(Map.of("media.televisions[0].fingerprint", fingerprint)))).isNotEmpty();
    }

    private static TelevisionProperties bindSamsung(final Map<String, String> overrides) {
        final Map<String, String> properties = new HashMap<>(Map.of(
            "media.televisions[0].id", "2",
            "media.televisions[0].vendor", "samsung",
            "media.televisions[0].room", "sanctum",
            "media.televisions[0].address", "192.0.2.16",
            "media.televisions[0].fingerprint", FINGERPRINT,
            "media.televisions[0].token", "token",
            "media.televisions[0].timeout", "5"));
        properties.putAll(overrides);
        return new Binder(new MapConfigurationPropertySource(properties))
            .bind("media", TelevisionProperties.class).get();
    }

    //HAS-542 / HAS-578: a Samsung is read without pairing, its IP Control needs the fingerprint and the token; no client
    //key
    @Test
    void should_bind_the_samsung_of_the_sanctum_with_its_fingerprint_and_token() {
        final TelevisionProperties samsung = bindSamsung(Map.of());

        assertThat(samsung.televisions()).extracting(Television::vendor, Television::room, Television::fingerprint,
                Television::token, Television::clientKey)
            .containsExactly(tuple(TelevisionVendor.SAMSUNG, RoomName.SANCTUM, FINGERPRINT, "token", null));
        assertThat(validator.validate(samsung)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"media.televisions[0].fingerprint", "media.televisions[0].token",
        "media.televisions[0].address"})
    void should_refuse_a_samsung_without_what_reaches_it(final String property) {
        assertThat(validator.validate(bindSamsung(Map.of(property, " ")))).isNotEmpty();
    }

    //the token is a secret like the client key
    @Test
    void should_leave_the_token_out_of_the_text_of_a_television() {
        assertThat(bindSamsung(Map.of("media.televisions[0].token", "secret-token")).televisions().getFirst().toString())
            .doesNotContain("secret-token");
    }

    @Test
    void should_refuse_no_television() {
        assertThat(validator.validate(new TelevisionProperties(List.of()))).isNotEmpty();
    }
}

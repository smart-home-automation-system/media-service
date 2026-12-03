package cloud.cholewa.media.television;

import cloud.cholewa.media.config.ExceptionHandlerConfig;
import cloud.cholewa.media.error.AmplifierException;
import cloud.cholewa.media.error.TelevisionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-537: POST /televisions/{id}/power and /input - 202, and every refusal with its status and its code for the dashboard
@WebFluxTest(TelevisionController.class)
@Import(ExceptionHandlerConfig.class)
@ActiveProfiles("test")
class TelevisionControllerTest {

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private TelevisionCommandService commandService;

    @ParameterizedTest
    @ValueSource(strings = {"on", "off"})
    void should_accept_a_power_command(final String state) {
        when(commandService.power(1, "on".equals(state), "dashboard", "Anna")).thenReturn(Mono.empty());

        webTestClient.post().uri("/televisions/1/power?state={state}&source=dashboard&member=Anna", state)
            .exchange()
            .expectStatus().isAccepted()
            .expectBody().isEmpty();
    }

    @Test
    void should_accept_an_input_command() {
        when(commandService.input(1, "HDMI_2", "dashboard", "Anna")).thenReturn(Mono.empty());

        webTestClient.post().uri("/televisions/1/input?input=HDMI_2&source=dashboard&member=Anna")
            .exchange()
            .expectStatus().isAccepted()
            .expectBody().isEmpty();
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
            Arguments.of(new TelevisionException.UnknownTelevision(9), 404, "UNKNOWN_TELEVISION"),
            Arguments.of(new TelevisionException.CommandNotSupported("samsung sanctum"), 409,
                "TELEVISION_COMMAND_NOT_SUPPORTED"),
            Arguments.of(new TelevisionException.Unavailable("not reached"), 503, "TELEVISION_UNAVAILABLE"),
            Arguments.of(new TelevisionException.Refused("refused"), 502, "TELEVISION_REFUSED"),
            Arguments.of(new TelevisionException.Timeout("no answer"), 504, "TELEVISION_TIMEOUT"),
            Arguments.of(new TelevisionException.WakeFailed("amx-service answered 502"), 502, "WAKE_FAILED"),
            Arguments.of(new AmplifierException.UnknownMember("Ola"), 400, "UNKNOWN_MEMBER"),
            Arguments.of(new AmplifierException.RegistryUnavailable(), 503, "REGISTRY_UNAVAILABLE"));
    }

    @ParameterizedTest
    @MethodSource("refusals")
    void should_answer_a_refusal_with_its_status_and_code(final RuntimeException refusal, final int status,
                                                          final String code) {
        when(commandService.power(anyInt(), anyBoolean(), anyString(), anyString())).thenReturn(Mono.error(refusal));

        webTestClient.post().uri("/televisions/1/power?state=off&source=dashboard&member=Anna")
            .exchange()
            .expectStatus().isEqualTo(status)
            .expectBody()
            .jsonPath("$.errors[0].code").isEqualTo(code);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/televisions/1/power?state=standby&source=dashboard&member=Anna",
        "/televisions/1/power?source=dashboard&member=Anna",
        "/televisions/1/power?state=on&source=panel&member=Anna",
        "/televisions/1/power?state=on&source=dashboard",
        "/televisions/0/power?state=on&source=dashboard&member=Anna",
        "/televisions/1/input?input=hdmi2&source=dashboard&member=Anna",
        "/televisions/1/input?input=HDMI_2;turnOff&source=dashboard&member=Anna",
        "/televisions/1/input?source=dashboard&member=Anna"
    })
    void should_refuse_a_command_that_is_not_one(final String uri) {
        webTestClient.post().uri(uri)
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(commandService);
    }

    //a command is a POST: a GET of the same path changes nothing
    @Test
    void should_not_command_on_a_get() {
        webTestClient.get().uri("/televisions/1/power?state=off&source=dashboard&member=Anna")
            .exchange()
            .expectStatus().isEqualTo(405);

        verifyNoInteractions(commandService);
    }
}

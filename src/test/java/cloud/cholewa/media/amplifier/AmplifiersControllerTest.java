package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.ExceptionHandlerConfig;
import cloud.cholewa.media.error.AmplifierException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-579: GET /amplifiers and POST /amplifiers/{id}/power - 202, and every refusal with its status and its code for the
//dashboard (HAS-580)
@WebFluxTest(AmplifiersController.class)
@Import(ExceptionHandlerConfig.class)
@ActiveProfiles("test")
class AmplifiersControllerTest {

    private static final String POWER = "/amplifiers/1/power?state=off&source=dashboard&member=Anna";

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private AmplifierPowerService powerService;

    //a state not known is left out, never sent as off
    @Test
    void should_answer_the_amplifiers() {
        when(powerService.amplifiers()).thenReturn(Flux.just(
            new AmplifierResponse(1, "denon", "on"), new AmplifierResponse(2, "denon", null)));

        webTestClient.get().uri("/amplifiers")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .json("""
                [{"id":1,"vendor":"denon","state":"on"},{"id":2,"vendor":"denon"}]""", true);
    }

    @Test
    void should_accept_a_switch_off() {
        when(powerService.power(1, false, "dashboard", "Anna")).thenReturn(Mono.empty());

        webTestClient.post().uri(POWER)
            .exchange()
            .expectStatus().isAccepted()
            .expectBody().isEmpty();
    }

    @Test
    void should_accept_a_switch_on() {
        when(powerService.power(1, true, "dashboard", "Anna")).thenReturn(Mono.empty());

        webTestClient.post().uri("/amplifiers/1/power?state=on&source=dashboard&member=Anna")
            .exchange()
            .expectStatus().isAccepted();
    }

    static Stream<Arguments> refusals() {
        return Stream.of(
            Arguments.of(new AmplifierException.UnknownAmplifier(1), 404, "UNKNOWN_AMPLIFIER"),
            Arguments.of(new AmplifierException.Refused("The receiver answered the other state"), 502, "AMPLIFIER_REFUSED"),
            Arguments.of(new AmplifierException.Unavailable("The amplifier could not be reached"), 503, "AMPLIFIER_UNAVAILABLE"),
            Arguments.of(new AmplifierException.Timeout("The amplifier did not answer in time"), 504, "AMPLIFIER_TIMEOUT"),
            Arguments.of(new AmplifierException.UnknownMember("Ola"), 400, "UNKNOWN_MEMBER"),
            Arguments.of(new AmplifierException.RegistryUnavailable(), 503, "REGISTRY_UNAVAILABLE"));
    }

    @ParameterizedTest
    @MethodSource("refusals")
    void should_answer_a_refusal_with_its_status_and_code(final AmplifierException refusal, final int status, final String code) {
        when(powerService.power(anyInt(), anyBoolean(), anyString(), anyString())).thenReturn(Mono.error(refusal));

        webTestClient.post().uri(POWER)
            .exchange()
            .expectStatus().isEqualTo(status)
            .expectBody()
            .jsonPath("$.errors[0].code").isEqualTo(code);
    }

    @Test
    void should_refuse_another_state() {
        webTestClient.post().uri("/amplifiers/1/power?state=standby&source=dashboard&member=Anna")
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(powerService);
    }

    @Test
    void should_refuse_another_source() {
        webTestClient.post().uri("/amplifiers/1/power?state=off&source=panel&member=Anna")
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(powerService);
    }

    @Test
    void should_refuse_a_command_without_a_member() {
        webTestClient.post().uri("/amplifiers/1/power?state=off&source=dashboard")
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(powerService);
    }

    //the command is a POST: a GET of the same path changes nothing
    @Test
    void should_not_switch_on_a_get() {
        webTestClient.get().uri(POWER)
            .exchange()
            .expectStatus().isEqualTo(405);

        verifyNoInteractions(powerService);
    }
}

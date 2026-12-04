package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.config.ExceptionHandlerConfig;
import cloud.cholewa.media.error.InvalidPeriodException;
import cloud.cholewa.media.error.TreadmillException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-540 / HAS-538: GET /treadmill, /treadmill/sessions and /treadmill/days, PUT /treadmill/automation - the shape the
//dashboard reads, what is not known left out, and a refused period or switch with its code
@WebFluxTest(TreadmillController.class)
@Import(ExceptionHandlerConfig.class)
@ActiveProfiles("test")
class TreadmillControllerTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final LocalDate DAY = AT.toLocalDate();

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private TreadmillService treadmillService;

    @Test
    void should_answer_the_status() {
        when(treadmillService.status())
            .thenReturn(Mono.just(new TreadmillStatusResponse(true, true, 320.5, AT, AT.minusMinutes(20), 1200,
                new TreadmillRuleResponse(true, RulePhase.FOLLOWING, AT.minusMinutes(21), AT.plusMinutes(10)))));

        webTestClient.get().uri("/treadmill")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                {"powered": true, "working": true, "power": 320.5, "readAt": "2026-12-03T19:00:00",
                 "since": "2026-12-03T18:40:00", "todaySeconds": 1200,
                 "rule": {"automation": true, "phase": "following", "since": "2026-12-03T18:39:00",
                          "offAt": "2026-12-03T19:10:00"}}""", true);
    }

    //not known is left out, never sent as off
    @Test
    void should_leave_out_what_is_not_known() {
        when(treadmillService.status())
            .thenReturn(Mono.just(new TreadmillStatusResponse(null, null, null, null, null, 0, null)));

        webTestClient.get().uri("/treadmill")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                {"todaySeconds": 0}""", true);
    }

    @Test
    void should_answer_the_sessions_of_a_period() {
        when(treadmillService.sessions(DAY.minusDays(1), DAY)).thenReturn(Flux.just(
            new TreadmillSessionResponse(1, AT.minusHours(24), AT.minusHours(23), 3600, 164.0),
            new TreadmillSessionResponse(2, AT, null, 600, 20.5)));

        webTestClient.get().uri("/treadmill/sessions?from=2026-12-02&to=2026-12-03")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                [{"id": 1, "startedAt": "2026-12-02T19:00:00", "endedAt": "2026-12-02T20:00:00", "seconds": 3600,
                  "energyWh": 164.0},
                 {"id": 2, "startedAt": "2026-12-03T19:00:00", "seconds": 600, "energyWh": 20.5}]""", true);
    }

    @Test
    void should_answer_the_days_of_a_period() {
        when(treadmillService.days(DAY, DAY)).thenReturn(Flux.just(new TreadmillDayResponse(DAY, 2, 2400, 120.0)));

        webTestClient.get().uri("/treadmill/days?from=2026-12-03&to=2026-12-03")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                [{"date": "2026-12-03", "sessions": 2, "seconds": 2400, "energyWh": 120.0}]""", true);
    }

    @Test
    void should_answer_an_invalid_period_with_its_code() {
        when(treadmillService.days(any(), any()))
            .thenReturn(Flux.error(new InvalidPeriodException("A period has at most 92 days")));

        webTestClient.get().uri("/treadmill/days?from=2026-01-01&to=2026-12-03")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody()
            .jsonPath("$.errors[0].code").isEqualTo("INVALID_PERIOD");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/treadmill/sessions?from=2026-12-01",
        "/treadmill/sessions?to=2026-12-01",
        "/treadmill/days?from=2026-12-01&to=yesterday",
        "/treadmill/days?from=03.12.2026&to=2026-12-03"
    })
    void should_refuse_a_period_that_is_not_one(final String uri) {
        webTestClient.get().uri(uri)
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(treadmillService);
    }

    //HAS-538: the switch of the television rule, answered with the rule as it stands
    @Test
    void should_switch_the_television_rule() {
        when(treadmillService.automation(new TreadmillAutomationRequest(false)))
            .thenReturn(Mono.just(new TreadmillRuleResponse(false, RulePhase.IDLE, null, null)));

        webTestClient.put().uri("/treadmill/automation")
            .contentType(MediaType.APPLICATION_JSON)
            .bodyValue("""
                {"enabled": false}""")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                {"automation": false, "phase": "idle"}""", true);
    }

    //no body is a switch without enabled - the code of the service
    @Test
    void should_refuse_a_switch_without_enabled() {
        when(treadmillService.automation(null))
            .thenReturn(Mono.error(new TreadmillException.InvalidAutomation("enabled is required")));

        webTestClient.put().uri("/treadmill/automation")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody()
            .jsonPath("$.errors[0].code").isEqualTo("INVALID_AUTOMATION");
    }
}

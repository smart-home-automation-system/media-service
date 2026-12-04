package cloud.cholewa.media.tracking;

import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.ExceptionHandlerConfig;
import cloud.cholewa.media.error.InvalidPeriodException;
import cloud.cholewa.media.error.TelevisionException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-535: GET /televisions, /televisions/{id}/sessions and /televisions/{id}/days - the shape the dashboard reads, what is
//not known left out, and a refused television or period with its code
@WebFluxTest(TelevisionUsageController.class)
@Import(ExceptionHandlerConfig.class)
@ActiveProfiles("test")
class TelevisionUsageControllerTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final LocalDate DAY = AT.toLocalDate();

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private TelevisionUsageService usageService;

    @Test
    void should_answer_every_television() {
        when(usageService.televisions()).thenReturn(Flux.just(
            new TelevisionResponse(1, "lg", RoomName.BEDROOM, "on", AT.minusMinutes(20), AT, "HDMI_2", 1500),
            new TelevisionResponse(2, "samsung", RoomName.SANCTUM, null, null, null, null, 0)));

        webTestClient.get().uri("/televisions")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                [{"id": 1, "vendor": "lg", "room": "bedroom", "state": "on", "since": "2026-12-03T18:40:00",
                  "checkedAt": "2026-12-03T19:00:00", "input": "HDMI_2", "todaySeconds": 1500},
                 {"id": 2, "vendor": "samsung", "room": "sanctum", "todaySeconds": 0}]""", true);
    }

    @Test
    void should_answer_the_sessions_of_a_period() {
        when(usageService.sessions(1, DAY.minusDays(1), DAY)).thenReturn(Flux.just(
            new TelevisionSessionResponse(4, AT.minusHours(24), AT.minusHours(23), 3600),
            new TelevisionSessionResponse(5, AT, null, 600)));

        webTestClient.get().uri("/televisions/1/sessions?from=2026-12-02&to=2026-12-03")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                [{"id": 4, "startedAt": "2026-12-02T19:00:00", "endedAt": "2026-12-02T20:00:00", "seconds": 3600},
                 {"id": 5, "startedAt": "2026-12-03T19:00:00", "seconds": 600}]""", true);
    }

    @Test
    void should_answer_every_day_of_a_period() {
        when(usageService.days(2, DAY.minusDays(1), DAY)).thenReturn(Flux.just(
            new TelevisionDayResponse(DAY.minusDays(1), 0, 0),
            new TelevisionDayResponse(DAY, 2, 5400)));

        webTestClient.get().uri("/televisions/2/days?from=2026-12-02&to=2026-12-03")
            .exchange()
            .expectStatus().isOk()
            .expectBody().json("""
                [{"date": "2026-12-02", "sessions": 0, "seconds": 0},
                 {"date": "2026-12-03", "sessions": 2, "seconds": 5400}]""", true);
    }

    @Test
    void should_answer_404_for_an_unknown_television() {
        when(usageService.days(3, DAY, DAY)).thenReturn(Flux.error(new TelevisionException.UnknownTelevision(3)));

        webTestClient.get().uri("/televisions/3/days?from=2026-12-03&to=2026-12-03")
            .exchange()
            .expectStatus().isNotFound()
            .expectBody().jsonPath("$.errors[0].code").isEqualTo("UNKNOWN_TELEVISION");
    }

    @Test
    void should_answer_400_for_an_invalid_period() {
        when(usageService.sessions(1, DAY, DAY.minusDays(1)))
            .thenReturn(Flux.error(new InvalidPeriodException("from 2026-12-03 is after to 2026-12-02")));

        webTestClient.get().uri("/televisions/1/sessions?from=2026-12-03&to=2026-12-02")
            .exchange()
            .expectStatus().isBadRequest()
            .expectBody().jsonPath("$.errors[0].code").isEqualTo("INVALID_PERIOD");
    }

    //a date that is not a date, or no date, never reaches the service
    @Test
    void should_refuse_a_period_that_is_not_dates() {
        webTestClient.get().uri("/televisions/1/days?from=yesterday&to=2026-12-03")
            .exchange()
            .expectStatus().isBadRequest();
        webTestClient.get().uri("/televisions/1/sessions?from=2026-12-03")
            .exchange()
            .expectStatus().isBadRequest();
        webTestClient.get().uri("/televisions/0/days?from=2026-12-03&to=2026-12-03")
            .exchange()
            .expectStatus().isBadRequest();

        verifyNoInteractions(usageService);
    }
}

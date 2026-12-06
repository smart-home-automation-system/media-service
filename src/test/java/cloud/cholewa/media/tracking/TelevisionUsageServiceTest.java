package cloud.cholewa.media.tracking;

import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.error.InvalidPeriodException;
import cloud.cholewa.media.error.TelevisionException;
import cloud.cholewa.media.television.TelevisionReading;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-535: the usage reads of the televisions against a mocked repository and the inputs as the tracker leaves them
class TelevisionUsageServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 19, 30, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Television LG =
        new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "localhost:1", "00".repeat(32), "key", null, TIMEOUT);
    private static final Television SAMSUNG =
        new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "localhost:1", null, null, null, TIMEOUT);

    private final TelevisionUsageRepository repository = mock(TelevisionUsageRepository.class);
    private final TelevisionInputs inputs = new TelevisionInputs();
    private final Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
    private final TelevisionUsageService sut =
        new TelevisionUsageService(new TelevisionProperties(List.of(LG, SAMSUNG)), repository, inputs, clock);

    @BeforeEach
    void setUp() {
        when(repository.state(anyInt())).thenReturn(Mono.empty());
        when(repository.days(anyInt(), any(), any(), any()))
            .thenReturn(Flux.just(new TelevisionDayResponse(TODAY, 0, 0)));
        when(repository.sessions(anyInt(), any(), any(), any())).thenReturn(Flux.empty());
    }

    //every television in the order of the list: its state, since when, the input of the latest reading, today's time
    @Test
    void should_tell_the_state_of_every_television() {
        inputs.read(LG, TelevisionReading.on("HDMI_2"));
        when(repository.state(LG.id()))
            .thenReturn(Mono.just(new StoredState(true, NOW.minusMinutes(20), NOW.minusSeconds(10), NOW.minusMinutes(20))));
        when(repository.state(SAMSUNG.id()))
            .thenReturn(Mono.just(new StoredState(false, NOW.minusHours(3), NOW.minusSeconds(20), null)));
        when(repository.days(LG.id(), TODAY.atStartOfDay(), TODAY.plusDays(1).atStartOfDay(), ZONE))
            .thenReturn(Flux.just(new TelevisionDayResponse(TODAY, 2, 1500)));

        sut.televisions().as(StepVerifier::create)
            .expectNext(new TelevisionResponse(1, "lg", RoomName.BEDROOM, "on", NOW.minusMinutes(20),
                NOW.minusSeconds(10), "HDMI_2", 1500))
            .expectNext(new TelevisionResponse(2, "samsung", RoomName.SANCTUM, "off", NOW.minusHours(3),
                NOW.minusSeconds(20), null, 0))
            .verifyComplete();
    }

    //before the first reading nothing is known; a reading older than the gap is not known either - never off
    @Test
    void should_leave_out_a_state_that_is_not_known() {
        inputs.read(LG, TelevisionReading.on("HDMI_2"));
        when(repository.state(LG.id()))
            .thenReturn(Mono.just(new StoredState(true, NOW.minusHours(1), NOW.minusMinutes(5).minusSeconds(1), NOW.minusHours(1))));

        sut.televisions().as(StepVerifier::create)
            .expectNext(new TelevisionResponse(1, "lg", RoomName.BEDROOM, null, null,
                NOW.minusMinutes(5).minusSeconds(1), null, 0))
            .expectNext(new TelevisionResponse(2, "samsung", RoomName.SANCTUM, null, null, null, null, 0))
            .verifyComplete();
    }

    //a reading exactly as old as the gap still counts
    @Test
    void should_keep_a_state_as_old_as_the_gap() {
        when(repository.state(SAMSUNG.id()))
            .thenReturn(Mono.just(new StoredState(true, NOW.minusHours(1), NOW.minusMinutes(5), null)));

        sut.televisions().skip(1).as(StepVerifier::create)
            .expectNext(new TelevisionResponse(2, "samsung", RoomName.SANCTUM, "on", NOW.minusHours(1),
                NOW.minusMinutes(5), null, 0))
            .verifyComplete();
    }

    //a gap in the readings (a Samsung without power reads FAILED) starts a new session without a change of the state:
    //on since the session in progress, not since the state last changed
    @Test
    void should_tell_on_since_the_session_in_progress() {
        when(repository.state(SAMSUNG.id()))
            .thenReturn(Mono.just(new StoredState(true, NOW.minusHours(5), NOW.minusSeconds(10), NOW.minusMinutes(30))));

        sut.televisions().skip(1).as(StepVerifier::create)
            .expectNext(new TelevisionResponse(2, "samsung", RoomName.SANCTUM, "on", NOW.minusMinutes(30),
                NOW.minusSeconds(10), null, 0))
            .verifyComplete();
    }

    //an ended session with its end; an open one seen lately without one; an open one not seen for longer than the gap
    //ended at its last sight
    @Test
    void should_read_the_sessions_of_a_period() {
        when(repository.sessions(SAMSUNG.id(), LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0),
            ZONE)).thenReturn(Flux.just(
            new StoredSession(1, NOW.minusHours(30), NOW.minusHours(29), NOW.minusHours(29), 3600),
            new StoredSession(2, NOW.minusHours(5), NOW.minusHours(4), null, 3600),
            new StoredSession(3, NOW.minusMinutes(20), NOW.minusSeconds(20), null, 20 * 60 - 20)));

        sut.sessions(SAMSUNG.id(), LocalDate.of(2026, 12, 1), TODAY).as(StepVerifier::create)
            .expectNext(new TelevisionSessionResponse(1, NOW.minusHours(30), NOW.minusHours(29), 3600))
            .expectNext(new TelevisionSessionResponse(2, NOW.minusHours(5), NOW.minusHours(4), 3600))
            .expectNext(new TelevisionSessionResponse(3, NOW.minusMinutes(20), null, 20 * 60 - 20))
            .verifyComplete();
    }

    @Test
    void should_read_every_day_of_a_period() {
        when(repository.days(LG.id(), LocalDateTime.of(2026, 12, 2, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0), ZONE))
            .thenReturn(Flux.just(new TelevisionDayResponse(TODAY.minusDays(1), 0, 0),
                new TelevisionDayResponse(TODAY, 1, 600)));

        sut.days(LG.id(), TODAY.minusDays(1), TODAY).as(StepVerifier::create)
            .expectNext(new TelevisionDayResponse(TODAY.minusDays(1), 0, 0))
            .expectNext(new TelevisionDayResponse(TODAY, 1, 600))
            .verifyComplete();
    }

    //an unknown television is refused before its period is judged; neither reaches the database
    @Test
    void should_refuse_an_unknown_television_and_an_invalid_period() {
        sut.sessions(3, TODAY, TODAY.minusDays(1)).as(StepVerifier::create)
            .verifyError(TelevisionException.UnknownTelevision.class);
        sut.days(3, TODAY, TODAY).as(StepVerifier::create)
            .verifyError(TelevisionException.UnknownTelevision.class);
        sut.sessions(LG.id(), TODAY, TODAY.minusDays(1)).as(StepVerifier::create)
            .verifyError(InvalidPeriodException.class);
        sut.days(LG.id(), TODAY.minusDays(92), TODAY).as(StepVerifier::create)
            .verifyError(InvalidPeriodException.class);

        verifyNoInteractions(repository);
    }
}

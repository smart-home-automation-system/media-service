package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.error.InvalidPeriodException;
import cloud.cholewa.media.error.TreadmillException;
import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.PlugReading.Failed;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-540: the reads of the treadmill against a mocked repository and the plug as the tracker leaves it
class TreadmillServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 3, 19, 30, 0);
    private static final LocalDate TODAY = NOW.toLocalDate();
    private static final TreadmillProperties PROPERTIES =
        new TreadmillProperties("192.0.2.36", 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), 8.0, 3);
    private static final RuleState IDLE = new RuleState(true, false, RulePhase.IDLE, null, null);
    private static final TreadmillRuleResponse IDLE_RULE = new TreadmillRuleResponse(true, RulePhase.IDLE, null, null);

    private final TreadmillSessionRepository repository = mock(TreadmillSessionRepository.class);
    private final TreadmillRuleRepository ruleRepository = mock(TreadmillRuleRepository.class);
    private final TreadmillPlug plug = new TreadmillPlug();
    private final Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
    private final TreadmillService sut = new TreadmillService(PROPERTIES, repository, ruleRepository, plug, clock);

    @BeforeEach
    void setUp() {
        when(repository.sessions(any(), any())).thenReturn(Flux.empty());
        when(repository.openSession()).thenReturn(Mono.empty());
        when(ruleRepository.state()).thenReturn(Mono.just(IDLE));
    }

    //the latest reading, the session in progress and the seconds of today's sessions
    @Test
    void should_tell_the_status_of_a_session_in_progress() {
        plug.update(new Answered(NOW.minusSeconds(5), true, 320.0, 1000.0, true));
        when(repository.sessions(TODAY.atStartOfDay(), TODAY.plusDays(1).atStartOfDay())).thenReturn(Flux.just(
            new TreadmillSession(1, NOW.minusHours(10), NOW.minusHours(9), NOW.minusHours(9), 300.0),
            new TreadmillSession(2, NOW.minusMinutes(20), NOW.minusSeconds(5), null, 100.0)));
        when(repository.openSession())
            .thenReturn(Mono.just(new OpenTreadmillSession(2, NOW.minusMinutes(20), NOW.minusSeconds(5), 1000.0)));

        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(true, true, 320.0, NOW.minusSeconds(5), NOW.minusMinutes(20),
                3600 + 20 * 60 - 5, IDLE_RULE))
            .verifyComplete();
    }

    //an open session not seen for longer than the pause does not go on - no since
    @Test
    void should_leave_out_the_start_of_a_session_that_no_longer_lasts() {
        plug.update(new Answered(NOW, true, 4.2, 1000.0, false));
        when(repository.openSession())
            .thenReturn(Mono.just(new OpenTreadmillSession(2, NOW.minusMinutes(20), NOW.minusMinutes(4), 1000.0)));

        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(true, false, 4.2, NOW, null, 0, IDLE_RULE))
            .verifyComplete();
    }

    //not known is left out, never off: no reading since the start, or the plug not answering
    @Test
    void should_leave_out_what_the_plug_did_not_tell() {
        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(null, null, null, null, null, 0, IDLE_RULE))
            .verifyComplete();

        plug.update(new Failed(NOW));
        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(null, null, null, null, null, 0, IDLE_RULE))
            .verifyComplete();
    }

    @Test
    void should_read_the_sessions_of_a_period() {
        when(repository.sessions(LocalDateTime.of(2026, 12, 1, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0)))
            .thenReturn(Flux.just(new TreadmillSession(1, NOW.minusMinutes(20), NOW.minusSeconds(5), null, 100.0)));

        sut.sessions(LocalDate.of(2026, 12, 1), TODAY).as(StepVerifier::create)
            .expectNext(new TreadmillSessionResponse(1, NOW.minusMinutes(20), null, 20 * 60 - 5, 100.0))
            .verifyComplete();
    }

    @Test
    void should_read_every_day_of_a_period() {
        when(repository.sessions(LocalDateTime.of(2026, 12, 2, 0, 0), LocalDateTime.of(2026, 12, 4, 0, 0)))
            .thenReturn(Flux.just(new TreadmillSession(1, NOW.minusMinutes(20), NOW, NOW, 100.0)));

        sut.days(TODAY.minusDays(1), TODAY).as(StepVerifier::create)
            .expectNext(new TreadmillDayResponse(TODAY.minusDays(1), 0, 0, 0.0))
            .expectNext(new TreadmillDayResponse(TODAY, 1, 20 * 60, 100.0))
            .verifyComplete();
    }

    //an invalid period never reaches the database
    @Test
    void should_refuse_an_invalid_period() {
        sut.sessions(TODAY, TODAY.minusDays(1)).as(StepVerifier::create)
            .verifyError(InvalidPeriodException.class);
        sut.days(TODAY.minusDays(92), TODAY).as(StepVerifier::create)
            .verifyError(InvalidPeriodException.class);

        verifyNoInteractions(repository);
    }

    //HAS-538: a rule in progress tells since when it follows the treadmill and when the television goes off
    @Test
    void should_tell_the_rule_in_progress() {
        when(ruleRepository.state()).thenReturn(Mono.just(
            new RuleState(true, true, RulePhase.FOLLOWING, NOW.minusMinutes(30), NOW.minusMinutes(2))));

        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(null, null, null, null, null, 0,
                new TreadmillRuleResponse(true, RulePhase.FOLLOWING, NOW.minusMinutes(30), NOW.plusMinutes(3))))
            .verifyComplete();
    }

    //HAS-584: the television is off and the plug is next - no "the television goes off at" any more
    @Test
    void should_tell_no_off_of_the_television_while_the_plug_is_next() {
        when(ruleRepository.state()).thenReturn(Mono.just(
            new RuleState(true, true, RulePhase.SWITCHING_PLUG_OFF, NOW.minusMinutes(30), NOW.minusMinutes(5))));

        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(null, null, null, null, null, 0,
                new TreadmillRuleResponse(true, RulePhase.SWITCHING_PLUG_OFF, NOW.minusMinutes(30), null)))
            .verifyComplete();
    }

    //the row of the rule missing: the rule is not known, the rest is answered
    @Test
    void should_leave_out_a_rule_that_is_not_known() {
        when(ruleRepository.state()).thenReturn(Mono.empty());

        sut.status().as(StepVerifier::create)
            .expectNext(new TreadmillStatusResponse(null, null, null, null, null, 0, null))
            .verifyComplete();
    }

    @Test
    void should_switch_the_rule() {
        when(ruleRepository.switchAutomation(false))
            .thenReturn(Mono.just(new RuleState(false, true, RulePhase.IDLE, null, null)));

        sut.automation(new TreadmillAutomationRequest(false)).as(StepVerifier::create)
            .expectNext(new TreadmillRuleResponse(false, RulePhase.IDLE, null, null))
            .verifyComplete();
    }

    //without enabled the switch is never written
    @Test
    void should_refuse_a_switch_without_enabled() {
        sut.automation(new TreadmillAutomationRequest(null)).as(StepVerifier::create)
            .verifyError(TreadmillException.InvalidAutomation.class);
        sut.automation(null).as(StepVerifier::create)
            .verifyError(TreadmillException.InvalidAutomation.class);

        verifyNoInteractions(ruleRepository);
    }
}

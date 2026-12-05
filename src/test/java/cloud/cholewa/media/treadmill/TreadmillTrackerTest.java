package cloud.cholewa.media.treadmill;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.PlugReading.Failed;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Seen;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
import cloud.cholewa.shelly.http.ShellyCallException;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.http.ShellyTimeouts;
import cloud.cholewa.shelly.model.EnergyCounter;
import cloud.cholewa.shelly.model.SwitchStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//HAS-540: the pass of the tracker against a mocked plug client and a mocked repository - never the plug or a database
class TreadmillTrackerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final String ADDRESS = "192.0.2.36";
    private static final TreadmillProperties PROPERTIES =
        new TreadmillProperties(ADDRESS, 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), 8.0, 3);
    private static final ShellyTimeouts TIMEOUTS = new ShellyTimeouts(Duration.ofSeconds(2), Duration.ofSeconds(4));

    private final MovingClock clock = new MovingClock(AT.atZone(ZONE).toInstant(), ZONE);
    private final ShellyRpcClient shellyRpcClient = mock(ShellyRpcClient.class);
    private final TreadmillSessionRepository repository = mock(TreadmillSessionRepository.class);
    private final TreadmillPlug plug = new TreadmillPlug();
    private final ListAppender<ILoggingEvent> trackerLog = new ListAppender<>();
    private TreadmillTracker sut;

    @BeforeEach
    void setUp() {
        when(repository.openSession()).thenReturn(Mono.empty());
        when(repository.write(any())).thenReturn(Mono.empty());
        sut = new TreadmillTracker(PROPERTIES, shellyRpcClient, TIMEOUTS, repository, plug, clock);
        trackerLog.start();
        trackerLogger().addAppender(trackerLog);
        //the failures below the threshold are DEBUG (HAS-582)
        trackerLogger().setLevel(Level.DEBUG);
    }

    @AfterEach
    void tearDown() {
        trackerLogger().detachAppender(trackerLog);
        trackerLogger().setLevel(null);
    }

    private static Logger trackerLogger() {
        return (Logger) LoggerFactory.getLogger(TreadmillTracker.class);
    }

    //the switch 0 of the plug; the belt works at 20 W and above
    @Test
    void should_start_a_session_when_the_belt_works() {
        plugAnswers(true, 20.0, 1000.5);

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        verify(shellyRpcClient).switchStatus(ADDRESS, 0);
        verify(repository).write(new Start(AT, 1000.5));
        assertThat(plug.latest()).contains(new Answered(AT, true, 20.0, 1000.5, true));
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("session started"));
    }

    //the plug on with the belt stopped: the reading is kept, no session starts
    @Test
    void should_keep_a_reading_of_a_stopped_belt_without_a_session() {
        plugAnswers(true, 19.9, 1000.5);

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Answered(AT, true, 19.9, 1000.5, false));
        verify(repository, never()).write(any());
    }

    //the relay off is never working, whatever the draw says
    @Test
    void should_never_judge_a_plug_switched_off_working() {
        plugAnswers(false, 25.0, 1000.5);

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Answered(AT, false, 25.0, 1000.5, false));
        verify(repository, never()).write(any());
    }

    @Test
    void should_move_the_last_sight_of_the_open_session() {
        plugAnswers(true, 320.0, 1001.0);
        when(repository.openSession())
            .thenReturn(Mono.just(new OpenTreadmillSession(7, AT.minusMinutes(5), AT.minusSeconds(10), 1000.0)));

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).write(new Seen(7, AT, 1.0, 1001.0));
    }

    @Test
    void should_end_the_open_session_after_a_longer_pause() {
        plugAnswers(true, 4.2, 1001.0);
        when(repository.openSession())
            .thenReturn(Mono.just(new OpenTreadmillSession(7, AT.minusMinutes(20), AT.minusMinutes(4), 1000.0)));

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).write(new End(7, AT.minusMinutes(4)));
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("session 7 ended"));
    }

    //a failed reading is not known: kept as the latest, nothing written - not even the end of a session
    @Test
    void should_change_nothing_on_a_failed_reading() {
        plugFails();

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Failed(AT));
        verify(repository, never()).openSession();
    }

    //HAS-582: two readings that failed and one that answered - DEBUG lines, no WARN and no INFO of the return
    @Test
    void should_not_warn_of_failed_readings_below_the_threshold() {
        plugFails();
        trackTimes(2);
        plugAnswers(true, 4.2, 1000.0);
        trackTimes(1);

        assertThat(messages(Level.DEBUG)).hasSize(2).allMatch(message -> message.contains("could not be read"));
        assertThat(messages(Level.WARN)).isEmpty();
        assertThat(messages(Level.INFO)).noneMatch(message -> message.contains("answers again"));
    }

    //HAS-582: the third failure in a row is the one WARN, however long the plug stays silent
    @Test
    void should_warn_once_when_the_failed_readings_reach_the_threshold() {
        plugFails();
        trackTimes(2);

        assertThat(messages(Level.WARN)).isEmpty();

        trackTimes(4);

        assertThat(messages(Level.WARN)).hasSize(1).first().asString()
            .contains("could not be read 3 times in a row", "no route");
        assertThat(messages(Level.DEBUG)).hasSize(2);
    }

    //HAS-582: the return is an INFO after a WARN only; the count starts again with it
    @Test
    void should_tell_the_return_of_the_plug_after_a_warn_only() {
        plugFails();
        trackTimes(3);
        plugAnswers(true, 4.2, 1000.0);
        trackTimes(1);

        assertThat(messages(Level.WARN)).hasSize(1);
        assertThat(messages(Level.INFO)).filteredOn(message -> message.contains("answers again")).hasSize(1);

        plugFails();
        trackTimes(2);
        plugAnswers(true, 4.2, 1000.0);
        trackTimes(1);

        assertThat(messages(Level.WARN)).hasSize(1);
        assertThat(messages(Level.INFO)).filteredOn(message -> message.contains("answers again")).hasSize(1);
    }

    //a status without the draw or the energy counter: the sessions cannot be judged from it
    @Test
    void should_take_a_status_without_its_draw_or_its_counter_as_a_failed_reading() {
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.just(new SwitchStatus().output(true)));

        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Failed(AT));
        verify(repository, never()).openSession();

        when(shellyRpcClient.switchStatus(ADDRESS, 0))
            .thenReturn(Mono.just(new SwitchStatus().output(true).apower(320.0).aenergy(new EnergyCounter())));
        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Failed(AT));
    }

    //a failed write: the pass completes, the reading is kept; a WARN at the first failure only, an INFO when the writes
    //work again
    @Test
    void should_warn_once_while_the_readings_cannot_be_stored_and_tell_when_they_can_again() {
        plugAnswers(true, 320.0, 1000.0);
        when(repository.openSession()).thenReturn(Mono.error(new IllegalStateException("down")));

        sut.trackOnce().as(StepVerifier::create).verifyComplete();
        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).contains(new Answered(AT, true, 320.0, 1000.0, true));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be stored", "down");

        when(repository.openSession()).thenReturn(Mono.empty());
        sut.trackOnce().as(StepVerifier::create).verifyComplete();

        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("stored again"));
        assertThat(messages(Level.WARN)).hasSize(1);
    }

    //the scheduled method is called once and subscribed for every run: "now" is read at every run, never frozen
    @Test
    void should_read_now_at_every_run_of_the_scheduled_pass() {
        plugAnswers(true, 320.0, 1000.0);
        final Mono<Void> pass = sut.track();

        pass.as(StepVerifier::create).verifyComplete();
        clock.moveBy(Duration.ofSeconds(10));
        pass.as(StepVerifier::create).verifyComplete();

        assertThat(plug.latest()).map(PlugReading::at).contains(AT.plusSeconds(10));
    }

    //a whole call of the plug the pass would cut every time - refused at the start
    @Test
    void should_refuse_a_call_of_the_plug_the_pass_would_cut() {
        final ShellyTimeouts slow = new ShellyTimeouts(Duration.ofSeconds(3), Duration.ofSeconds(5));

        assertThatIllegalStateException()
            .isThrownBy(() -> new TreadmillTracker(PROPERTIES, shellyRpcClient, slow, repository, plug, clock))
            .withMessageContaining("must be below PT8S");
    }

    private void plugAnswers(final boolean output, final double power, final double energyTotal) {
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.just(new SwitchStatus()
            .output(output).apower(power).aenergy(new EnergyCounter().total(energyTotal))));
    }

    private void plugFails() {
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.error(new ShellyCallException("no route")));
    }

    private void trackTimes(final int passes) {
        for (int pass = 0; pass < passes; pass++) {
            sut.trackOnce().as(StepVerifier::create).verifyComplete();
        }
    }

    private List<String> messages(final Level level) {
        return trackerLog.list.stream()
            .filter(event -> event.getLevel() == level)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    //a clock the test moves on
    private static final class MovingClock extends Clock {

        private Instant now;
        private final ZoneId zone;

        private MovingClock(final Instant now, final ZoneId zone) {
            this.now = now;
            this.zone = zone;
        }

        void moveBy(final Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return new MovingClock(now, zone);
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}

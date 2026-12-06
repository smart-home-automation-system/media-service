package cloud.cholewa.media.tracking;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.television.TelevisionReader;
import cloud.cholewa.media.television.TelevisionReading;
import cloud.cholewa.media.television.WakeWatch;
import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Seen;
import cloud.cholewa.media.tracking.SessionWrite.Start;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

//HAS-534: the pass of the tracker against fake readers and a mocked repository - never a television or a database
class TelevisionTrackerTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 2, 18, 30, 0);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Television LG =
        new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "localhost:1", "00".repeat(32), "key", null, TIMEOUT);
    private static final Television SAMSUNG =
        new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "localhost:1", null, null, null, TIMEOUT);

    private final MovingClock clock = new MovingClock(AT.atZone(ZONE).toInstant(), ZONE);
    private final TelevisionStateRepository repository = mock(TelevisionStateRepository.class);
    private final WakeWatch wakeWatch = mock(WakeWatch.class);
    private final TelevisionInputs inputs = new TelevisionInputs();
    private final Map<Integer, Mono<TelevisionReading>> readings = new ConcurrentHashMap<>();
    private final ListAppender<ILoggingEvent> trackerLog = new ListAppender<>();
    private TelevisionTracker sut;

    @BeforeEach
    void setUp() {
        when(repository.recordState(anyInt(), anyBoolean(), any())).thenReturn(Mono.empty());
        when(repository.openSession(anyInt())).thenReturn(Mono.empty());
        when(repository.write(any())).thenReturn(Mono.empty());
        readings.put(LG.id(), Mono.just(TelevisionReading.off()));
        readings.put(SAMSUNG.id(), Mono.just(TelevisionReading.off()));
        sut = new TelevisionTracker(new TelevisionProperties(List.of(LG, SAMSUNG)),
            List.of(reader(TelevisionVendor.LG), reader(TelevisionVendor.SAMSUNG)), repository, wakeWatch, inputs, clock);
        trackerLog.start();
        ((Logger) LoggerFactory.getLogger(TelevisionTracker.class)).addAppender(trackerLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(TelevisionTracker.class)).detachAppender(trackerLog);
    }

    //the state of every television of the list, from the reader of its vendor
    @Test
    void should_record_the_state_of_every_television() {
        readings.put(LG.id(), Mono.just(TelevisionReading.on("HDMI_2")));

        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(repository).recordState(LG.id(), true, AT);
        verify(repository).recordState(SAMSUNG.id(), false, AT);
        verify(repository).write(new Start(LG.id(), AT));
    }

    //HAS-537: every reading tells the watch of a wake, a FAILED one too - a television that never answers is not on
    @Test
    void should_tell_every_reading_to_the_watch_of_a_wake() {
        readings.put(LG.id(), Mono.just(TelevisionReading.on("HDMI_2")));
        readings.put(SAMSUNG.id(), Mono.just(TelevisionReading.failed()));

        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(wakeWatch).read(LG, TelevisionReading.on("HDMI_2"), AT.atZone(ZONE).toInstant());
        verify(wakeWatch).read(SAMSUNG, TelevisionReading.failed(), AT.atZone(ZONE).toInstant());
    }

    //HAS-535: the input of a reading on is kept for GET /televisions; off forgets it, a FAILED reading changes nothing
    @Test
    void should_keep_the_input_of_the_latest_reading() {
        readings.put(LG.id(), Mono.just(TelevisionReading.on("HDMI_2")));
        sut.trackAll().as(StepVerifier::create).verifyComplete();
        assertThat(inputs.input(LG.id())).contains("HDMI_2");

        readings.put(LG.id(), Mono.just(TelevisionReading.failed()));
        sut.trackAll().as(StepVerifier::create).verifyComplete();
        assertThat(inputs.input(LG.id())).contains("HDMI_2");

        readings.put(LG.id(), Mono.just(TelevisionReading.off()));
        sut.trackAll().as(StepVerifier::create).verifyComplete();
        assertThat(inputs.input(LG.id())).isEmpty();
        assertThat(inputs.input(SAMSUNG.id())).isEmpty();
    }

    //the scheduled method is called once and subscribed for every run: "now" is read at every run, never frozen
    @Test
    void should_read_now_at_every_run_of_the_scheduled_pass() {
        final Mono<Void> pass = sut.track();

        pass.as(StepVerifier::create).verifyComplete();
        clock.moveBy(Duration.ofSeconds(30));
        pass.as(StepVerifier::create).verifyComplete();

        verify(repository).recordState(LG.id(), false, AT);
        verify(repository).recordState(LG.id(), false, AT.plusSeconds(30));
    }

    //a session open and the television on again: its last sight moves
    @Test
    void should_move_the_last_sight_of_an_open_session() {
        readings.put(LG.id(), Mono.just(TelevisionReading.on("HDMI_2")));
        when(repository.openSession(LG.id())).thenReturn(Mono.just(new OpenSession(7, AT.minusSeconds(30))));

        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(repository).write(new Seen(7, AT));
    }

    @Test
    void should_end_an_open_session_when_the_television_is_off() {
        when(repository.openSession(SAMSUNG.id())).thenReturn(Mono.just(new OpenSession(8, AT.minusSeconds(30))));

        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(repository).write(new End(8, AT));
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("session 8 ended"));
    }

    //a FAILED reading is not known: nothing is written, not even the time of the check
    @Test
    void should_change_nothing_on_a_failed_reading() {
        readings.put(LG.id(), Mono.just(TelevisionReading.failed()));
        when(repository.openSession(LG.id())).thenReturn(Mono.just(new OpenSession(7, AT.minusSeconds(30))));

        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(repository, never()).recordState(eq(LG.id()), anyBoolean(), any());
        verify(repository, never()).openSession(LG.id());
        verify(repository).recordState(SAMSUNG.id(), false, AT);
    }

    //a television that hangs until its timeout never holds the other
    @Test
    void should_record_one_television_while_the_other_hangs() {
        readings.put(LG.id(), Mono.never());

        sut.trackAll().as(StepVerifier::create)
            .expectSubscription()
            .expectNoEvent(Duration.ofMillis(200))
            .thenCancel()
            .verify();

        verify(repository).recordState(SAMSUNG.id(), false, AT);
    }

    //a failed write of one television: the other is still stored, the pass completes; a WARN at the first failure only,
    //an INFO when its writes work again
    @Test
    void should_warn_once_while_a_television_cannot_be_stored_and_tell_when_it_can_again() {
        when(repository.recordState(LG.id(), false, AT)).thenReturn(Mono.error(new IllegalStateException("down")));

        sut.trackAll().as(StepVerifier::create).verifyComplete();
        sut.trackAll().as(StepVerifier::create).verifyComplete();

        verify(repository, times(2)).recordState(SAMSUNG.id(), false, AT);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be stored", "down");

        clock.moveBy(Duration.ofSeconds(30));
        sut.trackAll().as(StepVerifier::create).verifyComplete();

        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("stored again"));
        assertThat(messages(Level.WARN)).hasSize(1);
    }

    //every television of the list needs the reader of its vendor - refused at the start, not at the first pass
    @Test
    void should_refuse_a_television_without_a_reader() {
        final TelevisionProperties properties = new TelevisionProperties(List.of(LG, SAMSUNG));
        final List<TelevisionReader> lgOnly = List.of(reader(TelevisionVendor.LG));

        assertThatIllegalStateException()
            .isThrownBy(() -> new TelevisionTracker(properties, lgOnly, repository, wakeWatch, inputs, clock))
            .withMessageContaining("No reader");
    }

    //a timeout the pass would cut every time: an LG in standby is read off only once its timeout ran out
    @Test
    void should_refuse_a_timeout_the_pass_would_cut() {
        final Television slow = new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "localhost:1", "00".repeat(32),
            "key", null, TelevisionTracker.LIMIT);
        final TelevisionProperties properties = new TelevisionProperties(List.of(slow));
        final List<TelevisionReader> lgOnly = List.of(reader(TelevisionVendor.LG));

        assertThatIllegalStateException()
            .isThrownBy(() -> new TelevisionTracker(properties, lgOnly, repository, wakeWatch, inputs, clock))
            .withMessageContaining("must be below PT25S");
    }

    @Test
    void should_refuse_two_readers_of_one_vendor() {
        final TelevisionProperties properties = new TelevisionProperties(List.of(LG));
        final List<TelevisionReader> twoLg = List.of(reader(TelevisionVendor.LG), reader(TelevisionVendor.LG));

        assertThatIllegalStateException()
            .isThrownBy(() -> new TelevisionTracker(properties, twoLg, repository, wakeWatch, inputs, clock))
            .withMessageContaining("Two readers of LG");
    }

    private TelevisionReader reader(final TelevisionVendor vendor) {
        return new TelevisionReader() {
            @Override
            public TelevisionVendor vendor() {
                return vendor;
            }

            @Override
            public Mono<TelevisionReading> read(final Television television) {
                return Mono.defer(() -> readings.get(television.id()));
            }
        };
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

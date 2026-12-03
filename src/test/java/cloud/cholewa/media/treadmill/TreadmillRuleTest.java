package cloud.cholewa.media.treadmill;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.error.TelevisionException;
import cloud.cholewa.media.television.TelevisionClient;
import cloud.cholewa.media.television.TelevisionWake;
import cloud.cholewa.media.television.WakeWatch;
import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.PlugReading.Failed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.slf4j.LoggerFactory;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-538: the pass of the television rule against the plug as the tracker leaves it, a mocked state and mocked commands -
//never a television, amx-service or a database
class TreadmillRuleTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final String FINGERPRINT = "AA:".repeat(31) + "AA";
    private static final Television LG =
        new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "192.0.2.1", FINGERPRINT, "key", Duration.ofSeconds(5));
    private static final Television SAMSUNG =
        new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "192.0.2.2", null, null, Duration.ofSeconds(5));
    private static final TelevisionProperties TELEVISIONS = new TelevisionProperties(List.of(LG, SAMSUNG));
    private static final TreadmillProperties PROPERTIES =
        new TreadmillProperties("192.0.2.36", 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(10));
    private static final RuleState IDLE_OFF = new RuleState(true, false, RulePhase.IDLE, null, null);

    private final Clock clock = Clock.fixed(AT.atZone(ZONE).toInstant(), ZONE);
    private final TreadmillPlug plug = new TreadmillPlug();
    private final TreadmillRuleRepository repository = mock(TreadmillRuleRepository.class);
    private final TelevisionClient televisionClient = mock(TelevisionClient.class);
    private final TelevisionWake televisionWake = mock(TelevisionWake.class);
    private final ListAppender<ILoggingEvent> ruleLog = new ListAppender<>();
    private TreadmillRule sut;

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenReturn(Mono.empty());
        when(televisionWake.wake()).thenReturn(Mono.empty());
        when(televisionClient.switchInput(any(), any())).thenReturn(Mono.empty());
        when(televisionClient.turnOff(any())).thenReturn(Mono.empty());
        sut = rule(PROPERTIES, TELEVISIONS);
        ruleLog.start();
        ((Logger) LoggerFactory.getLogger(TreadmillRule.class)).addAppender(ruleLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(TreadmillRule.class)).detachAppender(ruleLog);
    }

    private TreadmillRule rule(final TreadmillProperties properties, final TelevisionProperties televisions) {
        return new TreadmillRule(properties, televisions, plug, repository, televisionClient, televisionWake,
            new WakeWatch(), clock);
    }

    private void state(final RuleState state) {
        when(repository.state()).thenReturn(Mono.just(state));
    }

    private List<String> messages(final Level level) {
        return ruleLog.list.stream()
            .filter(event -> event.getLevel() == level)
            .map(ILoggingEvent::getFormattedMessage)
            .toList();
    }

    //no reading since the start, or the plug not answering: the rule holds where it is, the state is not even read
    @Test
    void should_hold_the_rule_without_a_reading_that_answered() {
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        plug.update(new Failed(AT));
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(repository, televisionClient, televisionWake);
    }

    //the switch-on of the plug wakes the LG - never the Samsung - and the rule waits for the input
    @Test
    void should_wake_the_television_when_the_plug_is_switched_on() {
        plug.update(new Answered(AT, true, 4.2, 1000.0, false));
        state(IDLE_OFF);

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        final InOrder order = inOrder(repository, televisionWake);
        order.verify(repository).save(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        order.verify(televisionWake).wake();
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("switched on") && message.contains("woken"));
    }

    //the state of a wake is stored before it: a write that fails sends no wake - never a wake every pass
    @Test
    void should_send_no_wake_when_its_state_cannot_be_stored() {
        plug.update(new Answered(AT, true, 4.2, 1000.0, false));
        state(IDLE_OFF);
        when(repository.save(any())).thenReturn(Mono.error(new IllegalStateException("read only")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(televisionWake);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be read or stored");
    }

    //the scheduled method is called once and subscribed for every run: the plug is read anew at every run
    @Test
    void should_read_the_plug_at_every_run_of_the_scheduled_pass() {
        state(IDLE_OFF);
        final Mono<Void> pass = sut.follow();

        plug.update(new Answered(AT, false, 0.0, 1000.0, false));
        pass.as(StepVerifier::create).verifyComplete();
        verifyNoInteractions(televisionWake);

        plug.update(new Answered(AT.plusSeconds(15), true, 4.2, 1000.0, false));
        pass.as(StepVerifier::create).verifyComplete();
        verify(televisionWake).wake();
    }

    //a failed wake is a WARN, and the input is tried all the same - the television may be on
    @Test
    void should_try_the_input_after_a_failed_wake() {
        plug.update(new Answered(AT, true, 4.2, 1000.0, false));
        state(IDLE_OFF);
        when(televisionWake.wake()).thenReturn(Mono.error(new TelevisionException.WakeFailed("amx-service answered 502")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("was not woken", "WAKE_FAILED");
    }

    //the input taken: the rule follows
    @Test
    void should_switch_the_television_to_the_input_of_the_treadmill() {
        plug.update(new Answered(AT.plusSeconds(15), true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(televisionClient).switchInput(LG, "HDMI_2");
        verify(repository).save(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT));
    }

    //a television still coming up takes no input: nothing stored, the next pass sends it again - an INFO, not a WARN
    @Test
    void should_send_the_input_again_when_it_was_not_taken() {
        plug.update(new Answered(AT.plusSeconds(15), true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        when(televisionClient.switchInput(any(), any()))
            .thenReturn(Mono.error(new TelevisionException.Unavailable("not reached")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository, never()).save(any());
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("did not take HDMI_2 yet"));
        assertThat(messages(Level.WARN)).isEmpty();
    }

    @Test
    void should_warn_when_the_input_is_given_up() {
        plug.update(new Answered(AT.plusMinutes(2), true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(televisionClient, never()).switchInput(any(), any());
        verify(repository).save(new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("did not take HDMI_2");
    }

    //10 minutes without the belt: off, the rule ends
    @Test
    void should_switch_the_television_off() {
        plug.update(new Answered(AT.plusMinutes(40), true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT.plusMinutes(30)));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(televisionClient).turnOff(LG);
        verify(repository).save(new RuleState(true, true, RulePhase.IDLE, null, null));
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("switched off"));
    }

    //an LG not reached is in standby already: the rule ends without a WARN
    @Test
    void should_end_the_rule_when_the_television_is_off_already() {
        plug.update(new Answered(AT.plusMinutes(40), false, 0.0, 1000.0, false));
        state(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT.plusMinutes(30)));
        when(televisionClient.turnOff(any())).thenReturn(Mono.error(new TelevisionException.Unavailable("not reached")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, false, RulePhase.IDLE, null, null));
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("off already"));
        assertThat(messages(Level.WARN)).isEmpty();
    }

    //a refused off is a WARN with its code and not repeated
    @Test
    void should_warn_when_the_television_refused_the_off() {
        plug.update(new Answered(AT.plusMinutes(40), true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT.plusMinutes(30)));
        when(televisionClient.turnOff(any())).thenReturn(Mono.error(new TelevisionException.Refused("refused")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, true, RulePhase.IDLE, null, null));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("TELEVISION_REFUSED");
    }

    //a reading that changes nothing is not written
    @Test
    void should_write_nothing_when_nothing_changed() {
        plug.update(new Answered(AT, true, 4.2, 1000.0, false));
        state(new RuleState(true, true, RulePhase.FOLLOWING, AT.minusMinutes(5), AT.minusMinutes(5)));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository, never()).save(any());
        verifyNoInteractions(televisionClient, televisionWake);
    }

    //a failed read of the state sends nothing; a WARN at the first failure only, an INFO when it works again
    @Test
    void should_send_nothing_without_the_state_and_warn_once() {
        plug.update(new Answered(AT, true, 4.2, 1000.0, false));
        when(repository.state()).thenReturn(Mono.error(new IllegalStateException("no connection")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(televisionClient, televisionWake);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be read or stored");

        state(new RuleState(true, true, RulePhase.IDLE, null, null));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("read and stored again"));
    }

    //refused at the start: the Samsung, a television not in the list, a timeout the pass would cut
    @Test
    void should_refuse_a_television_the_rule_cannot_switch() {
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(withTelevision(2), TELEVISIONS))
            .withMessageContaining("lg television only");
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(withTelevision(3), TELEVISIONS))
            .withMessageContaining("is not a television");

        final Television slow = new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "192.0.2.1", FINGERPRINT, "key",
            TreadmillRule.LIMIT);
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(PROPERTIES, new TelevisionProperties(List.of(slow))))
            .withMessageContaining("must be below");
    }

    private static TreadmillProperties withTelevision(final int television) {
        return new TreadmillProperties("192.0.2.36", 20.0, Duration.ofMinutes(3), television, "HDMI_2",
            Duration.ofMinutes(10));
    }
}

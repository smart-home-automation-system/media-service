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
import cloud.cholewa.shelly.http.ShellyCallException;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.http.ShellyTimeouts;
import cloud.cholewa.shelly.model.SwitchStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-538: the pass of the television rule against the plug as the tracker leaves it, a mocked state and mocked commands -
//never a television, amx-service or a database. HAS-584: the plug after its television against a mocked client of the
//plug - never the plug itself
class TreadmillRuleTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 0);
    private static final LocalDateTime PLUG_PASS = AT.plusMinutes(35).plusSeconds(15);
    private static final String ADDRESS = "192.0.2.36";
    private static final String FINGERPRINT = "AA:".repeat(31) + "AA";
    private static final Television LG =
        new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "192.0.2.1", FINGERPRINT, "key", null, Duration.ofSeconds(5));
    private static final Television SAMSUNG =
        new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "192.0.2.2", null, null, null, Duration.ofSeconds(5));
    private static final TelevisionProperties TELEVISIONS = new TelevisionProperties(List.of(LG, SAMSUNG));
    private static final TreadmillProperties PROPERTIES =
        new TreadmillProperties(ADDRESS, 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), 8.0, 3);
    private static final ShellyTimeouts TIMEOUTS = new ShellyTimeouts(Duration.ofSeconds(2), Duration.ofSeconds(4));
    private static final RuleState IDLE_OFF = new RuleState(true, false, RulePhase.IDLE, null, null);
    private static final RuleState IDLE_ON = new RuleState(true, true, RulePhase.IDLE, null, null);
    private static final RuleState FOLLOWING = new RuleState(true, true, RulePhase.FOLLOWING, AT, AT.plusMinutes(30));
    private static final RuleState PLUG_NEXT =
        new RuleState(true, true, RulePhase.SWITCHING_PLUG_OFF, AT, AT.plusMinutes(30));

    private final Clock clock = Clock.fixed(AT.atZone(ZONE).toInstant(), ZONE);
    private final TreadmillPlug plug = new TreadmillPlug();
    private final TreadmillRuleRepository repository = mock(TreadmillRuleRepository.class);
    private final TelevisionClient televisionClient = mock(TelevisionClient.class);
    private final TelevisionWake televisionWake = mock(TelevisionWake.class);
    private final ShellyRpcClient shellyRpcClient = mock(ShellyRpcClient.class);
    private final ListAppender<ILoggingEvent> ruleLog = new ListAppender<>();
    private TreadmillRule sut;

    @BeforeEach
    void setUp() {
        when(repository.save(any())).thenReturn(Mono.empty());
        when(televisionWake.wake()).thenReturn(Mono.empty());
        when(televisionClient.switchInput(any(), any())).thenReturn(Mono.empty());
        when(televisionClient.turnOff(any())).thenReturn(Mono.empty());
        when(shellyRpcClient.switchSet(ADDRESS, 0, false)).thenReturn(Mono.empty());
        sut = rule(PROPERTIES, TELEVISIONS, TIMEOUTS);
        ruleLog.start();
        ((Logger) LoggerFactory.getLogger(TreadmillRule.class)).addAppender(ruleLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(TreadmillRule.class)).detachAppender(ruleLog);
    }

    private TreadmillRule rule(final TreadmillProperties properties, final TelevisionProperties televisions,
                               final ShellyTimeouts timeouts) {
        return rule(properties, televisions, timeouts, clock);
    }

    private TreadmillRule rule(final TreadmillProperties properties, final TelevisionProperties televisions,
                               final ShellyTimeouts timeouts, final Clock at) {
        return new TreadmillRule(properties, televisions, plug, repository, televisionClient, televisionWake,
            new WakeWatch(), shellyRpcClient, timeouts, at);
    }

    private void state(final RuleState state) {
        when(repository.state()).thenReturn(Mono.just(state));
    }

    private static Answered standby(final LocalDateTime at) {
        return new Answered(at, true, 4.2, 1000.0, false);
    }

    private static Answered working(final LocalDateTime at) {
        return new Answered(at, true, 320.0, 1000.0, true);
    }

    //what the plug answers to the read of the rule right before the command
    private void plugAnswersNow(final SwitchStatus status) {
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.just(status));
    }

    private void verifyThePlugWasNeverSwitched() {
        verify(shellyRpcClient, never()).switchSet(any(), anyInt(), anyBoolean());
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

        verifyNoInteractions(repository, televisionClient, televisionWake, shellyRpcClient);
    }

    //the switch-on of the plug wakes the LG - never the Samsung - and the rule waits for the input
    @Test
    void should_wake_the_television_when_the_plug_is_switched_on() {
        plug.update(standby(AT));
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
        plug.update(standby(AT));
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

        plug.update(standby(AT.plusSeconds(15)));
        pass.as(StepVerifier::create).verifyComplete();
        verify(televisionWake).wake();
    }

    //a failed wake is a WARN, and the input is tried all the same - the television may be on
    @Test
    void should_try_the_input_after_a_failed_wake() {
        plug.update(standby(AT));
        state(IDLE_OFF);
        when(televisionWake.wake()).thenReturn(Mono.error(new TelevisionException.WakeFailed("amx-service answered 502")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("was not woken", "WAKE_FAILED");
    }

    //the input taken: the rule follows
    @Test
    void should_switch_the_television_to_the_input_of_the_treadmill() {
        plug.update(standby(AT.plusSeconds(15)));
        state(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(televisionClient).switchInput(LG, "HDMI_2");
        verify(repository).save(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT));
    }

    //a television still coming up takes no input: nothing stored, the next pass sends it again - an INFO, not a WARN
    @Test
    void should_send_the_input_again_when_it_was_not_taken() {
        plug.update(standby(AT.plusSeconds(15)));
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
        plug.update(standby(AT.plusMinutes(2)));
        state(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(televisionClient, never()).switchInput(any(), any());
        verify(repository).save(new RuleState(true, true, RulePhase.INPUT_FAILED, AT, AT));
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("did not take HDMI_2");
    }

    //5 minutes without the belt: off. The end of the rule is stored before the command - an off is never sent twice - and
    //"the plug is next" only once the off was carried out; the plug itself waits for the next pass
    @Test
    void should_switch_the_television_off_and_leave_the_plug_to_the_next_pass() {
        plug.update(standby(AT.plusMinutes(35)));
        state(FOLLOWING);

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        final InOrder order = inOrder(repository, televisionClient);
        order.verify(repository).save(IDLE_ON);
        order.verify(televisionClient).turnOff(LG);
        order.verify(repository).save(PLUG_NEXT);
        verifyNoInteractions(shellyRpcClient);
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("switched off, the plug of the treadmill is next"));
    }

    //an off whose state cannot be stored is not sent - never an off every pass
    @Test
    void should_send_no_off_when_its_state_cannot_be_stored() {
        plug.update(standby(AT.plusMinutes(35)));
        state(FOLLOWING);
        when(repository.save(any())).thenReturn(Mono.error(new IllegalStateException("read only")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(televisionClient, shellyRpcClient);
    }

    //an LG not reached is in standby already - switched off with its remote: no WARN, and the plug is next all the same
    //(owner, 2026-12-04)
    @Test
    void should_switch_the_plug_off_next_when_the_television_is_off_already() {
        plug.update(standby(AT.plusMinutes(35)));
        state(FOLLOWING);
        when(televisionClient.turnOff(any())).thenReturn(Mono.error(new TelevisionException.Unavailable("not reached")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(PLUG_NEXT);
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("off already"));
        assertThat(messages(Level.WARN)).isEmpty();
    }

    //the plug only after its television (owner, 2026-12-04): an off the television refused is a WARN with its code, not
    //repeated, and the rule ends with the plug left on
    @Test
    void should_leave_the_plug_on_when_the_television_refused_the_off() {
        plug.update(standby(AT.plusMinutes(35)));
        state(FOLLOWING);
        when(televisionClient.turnOff(any())).thenReturn(Mono.error(new TelevisionException.Refused("refused")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository, times(1)).save(any());
        verify(repository).save(IDLE_ON);
        verifyNoInteractions(shellyRpcClient);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString()
            .contains("TELEVISION_REFUSED", "the plug of the treadmill is left on");
    }

    //an off the television did not answer in time may have been carried out or not: the plug is left on
    @Test
    void should_leave_the_plug_on_when_the_television_did_not_answer_the_off() {
        plug.update(standby(AT.plusMinutes(35)));
        state(FOLLOWING);
        when(televisionClient.turnOff(any())).thenReturn(Mono.error(new TelevisionException.Timeout("no answer")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository, times(1)).save(any());
        verify(repository).save(IDLE_ON);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("TELEVISION_TIMEOUT");
    }

    //HAS-584: the television is off, the latest reading and a read right before the command show the belt standing - the
    //relay of the plug is switched off, once, after the end of the rule was stored
    @Test
    void should_switch_the_plug_off_after_its_television() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        plugAnswersNow(new SwitchStatus().output(true).apower(4.4));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        final InOrder order = inOrder(repository, shellyRpcClient);
        order.verify(repository).save(IDLE_ON);
        order.verify(shellyRpcClient).switchStatus(ADDRESS, 0);
        order.verify(shellyRpcClient).switchSet(ADDRESS, 0, false);
        order.verify(repository).save(IDLE_OFF);
        verifyNoInteractions(televisionClient, televisionWake);
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("the plug of the treadmill switched off"));
        assertThat(messages(Level.WARN)).isEmpty();
    }

    //the belt worked long ago: the readings of the tracker do not hold the plug
    @Test
    void should_switch_the_plug_off_when_the_tracker_saw_the_belt_work_long_ago() {
        plug.update(working(AT.plusMinutes(30)));
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        plugAnswersNow(new SwitchStatus().output(true).apower(4.4));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(shellyRpcClient).switchSet(ADDRESS, 0, false);
    }

    //the state of the switch-off is stored before it: a write that fails sends nothing to the plug
    @Test
    void should_send_nothing_to_the_plug_when_its_state_cannot_be_stored() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        when(repository.save(any())).thenReturn(Mono.error(new IllegalStateException("read only")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(shellyRpcClient);
    }

    //power is never taken from a working belt (owner, 2026-12-04). A reading of the tracker that no pass of the rule met
    //saw the belt work within off-after: the plug is not even read, the rule ends
    @Test
    void should_leave_the_plug_on_when_the_tracker_saw_the_belt_work_within_off_after() {
        plug.update(working(AT.plusMinutes(33)));
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(IDLE_ON);
        verifyNoInteractions(shellyRpcClient);
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("its plug is left on"));
    }

    //the belt started between the reading of the tracker and the command: the read right before the command sees a draw
    //that is not the standby one - at standby-power exactly, in the band of a starting belt, at work
    @ParameterizedTest
    @ValueSource(doubles = {8.0, 12.0, 34.0, 320.0})
    void should_leave_the_plug_on_when_it_draws_more_than_its_standby_right_before_the_command(final double power) {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        plugAnswersNow(new SwitchStatus().output(true).apower(power));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(IDLE_ON);
        verifyThePlugWasNeverSwitched();
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("Nothing is sent to the plug of the treadmill"));
    }

    //a read without the draw, or with the relay off already, proves nothing: nothing is sent
    @Test
    void should_send_nothing_when_the_read_before_the_command_does_not_show_the_belt_standing() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);

        plugAnswersNow(new SwitchStatus().output(true));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        plugAnswersNow(new SwitchStatus().output(false).apower(0.0));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        plugAnswersNow(new SwitchStatus().apower(4.4));
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyThePlugWasNeverSwitched();
    }

    //a plug that does not answer the read before the command is left on, with a WARN
    @Test
    void should_leave_the_plug_on_when_it_cannot_be_read_before_the_command() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.error(new ShellyCallException("no route")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(IDLE_ON);
        verifyThePlugWasNeverSwitched();
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be read", "left on");
    }

    //the read before the command is cut early enough for the command to fit the pass: one that hangs sends nothing
    @Test
    void should_leave_the_plug_on_when_the_read_before_the_command_hangs() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        when(shellyRpcClient.switchStatus(ADDRESS, 0)).thenReturn(Mono.never());

        StepVerifier.withVirtualTime(sut::followOnce)
            .expectSubscription()
            .expectNoEvent(TreadmillRule.PLUG_READ_LIMIT.minusMillis(1))
            .thenAwait(Duration.ofMillis(1))
            .verifyComplete();

        verifyThePlugWasNeverSwitched();
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be read");
    }

    //the latest reading of the tracker already shows a draw above the standby: the plug is not even read
    @Test
    void should_leave_the_plug_on_when_the_latest_reading_is_not_a_standing_belt() {
        plug.update(new Answered(PLUG_PASS, true, 12.0, 1000.0, false));
        state(PLUG_NEXT);

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(IDLE_ON);
        verifyNoInteractions(shellyRpcClient);
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("the plug is left on"));
    }

    //a command the plug did not take is a WARN and never sent again: the rule ended before it
    @Test
    void should_not_repeat_a_switch_off_the_plug_did_not_take() {
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        plugAnswersNow(new SwitchStatus().output(true).apower(4.4));
        when(shellyRpcClient.switchSet(ADDRESS, 0, false)).thenReturn(Mono.error(new ShellyCallException("no route")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("was not switched off");
        verify(repository, never()).save(IDLE_OFF);

        plug.update(standby(PLUG_PASS.plusSeconds(10)));
        state(IDLE_ON);
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(shellyRpcClient, times(1)).switchSet(ADDRESS, 0, false);
    }

    //the plug took the switch-off, so its relay is stored as off: switched on again before a pass met a reading with the
    //relay off, it is a switch-on like any other and the television is woken. A reading that may have been taken before
    //the switch-off - the one the pass judged, one that came within a whole call of the plug after it - holds the rule:
    //its relay on is no switch-on
    @Test
    void should_take_a_switch_on_right_after_the_switch_off_of_the_plug_for_one() {
        final LocalDateTime commandAt = PLUG_PASS.plusSeconds(1);
        sut = rule(PROPERTIES, TELEVISIONS, TIMEOUTS, Clock.fixed(commandAt.atZone(ZONE).toInstant(), ZONE));
        plug.update(standby(PLUG_PASS));
        state(PLUG_NEXT);
        plugAnswersNow(new SwitchStatus().output(true).apower(4.4));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        verify(repository).save(IDLE_OFF);

        state(IDLE_OFF);
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        plug.update(standby(commandAt.plus(TIMEOUTS.call())));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        verifyNoInteractions(televisionWake);

        final LocalDateTime switchedOnAt = commandAt.plusSeconds(12);
        plug.update(standby(switchedOnAt));
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, true, RulePhase.SWITCHING_INPUT, switchedOnAt, switchedOnAt));
        verify(televisionWake).wake();
        verify(shellyRpcClient, times(1)).switchSet(ADDRESS, 0, false);
    }

    //the plug switched off by hand meanwhile: nothing is read and nothing sent, the rule ends
    @Test
    void should_send_nothing_to_a_plug_that_is_off_already() {
        plug.update(new Answered(PLUG_PASS, false, 0.0, 1000.0, false));
        state(PLUG_NEXT);

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository).save(new RuleState(true, false, RulePhase.IDLE, null, null));
        verifyNoInteractions(shellyRpcClient);
    }

    //a plug the rule does not follow is never touched: on for long without a rule, or the switch of the rule off
    @Test
    void should_never_touch_a_plug_outside_the_rule() {
        plug.update(standby(AT.plusHours(3)));

        state(IDLE_ON);
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        state(new RuleState(true, null, RulePhase.IDLE, null, null));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        state(new RuleState(false, true, RulePhase.IDLE, null, null));
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        state(new RuleState(false, false, RulePhase.IDLE, null, null));
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(shellyRpcClient, televisionClient, televisionWake);
    }

    //a reading that changes nothing is not written
    @Test
    void should_write_nothing_when_nothing_changed() {
        plug.update(standby(AT));
        state(new RuleState(true, true, RulePhase.FOLLOWING, AT.minusMinutes(3), AT.minusMinutes(3)));

        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verify(repository, never()).save(any());
        verifyNoInteractions(televisionClient, televisionWake, shellyRpcClient);
    }

    //a failed read of the state sends nothing; a WARN at the first failure only, an INFO when it works again
    @Test
    void should_send_nothing_without_the_state_and_warn_once() {
        plug.update(standby(AT));
        when(repository.state()).thenReturn(Mono.error(new IllegalStateException("no connection")));

        sut.followOnce().as(StepVerifier::create).verifyComplete();
        sut.followOnce().as(StepVerifier::create).verifyComplete();

        verifyNoInteractions(televisionClient, televisionWake, shellyRpcClient);
        assertThat(messages(Level.WARN)).hasSize(1).first().asString().contains("could not be read or stored");

        state(IDLE_ON);
        sut.followOnce().as(StepVerifier::create).verifyComplete();
        assertThat(messages(Level.INFO)).anyMatch(message -> message.contains("read and stored again"));
    }

    //refused at the start: the Samsung, a television not in the list, a timeout the pass would cut
    @Test
    void should_refuse_a_television_the_rule_cannot_switch() {
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(withTelevision(2), TELEVISIONS, TIMEOUTS))
            .withMessageContaining("lg television only");
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(withTelevision(3), TELEVISIONS, TIMEOUTS))
            .withMessageContaining("is not a television");

        final Television slow = new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "192.0.2.1", FINGERPRINT, "key", null,
            TreadmillRule.LIMIT);
        assertThatIllegalStateException()
            .isThrownBy(() -> rule(PROPERTIES, new TelevisionProperties(List.of(slow)), TIMEOUTS))
            .withMessageContaining("must be below");
    }

    //refused at the start: a standby draw that is not below the working one would call a working belt standing
    @ParameterizedTest
    @ValueSource(doubles = {20.0, 35.0})
    void should_refuse_a_standby_draw_that_is_not_below_the_working_one(final double standbyPower) {
        final TreadmillProperties unsafe =
            new TreadmillProperties(ADDRESS, 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), standbyPower, 3);

        assertThatIllegalStateException()
            .isThrownBy(() -> rule(unsafe, TELEVISIONS, TIMEOUTS))
            .withMessageContaining("media.treadmill.standby-power", "must be below media.treadmill.working-power");
    }

    //refused at the start: the read of the plug and the command after it must fit one pass
    @Test
    void should_refuse_a_call_of_the_plug_that_does_not_fit_the_pass_after_its_read() {
        final ShellyTimeouts slow = new ShellyTimeouts(Duration.ofSeconds(4), Duration.ofSeconds(4));

        assertThatIllegalStateException()
            .isThrownBy(() -> rule(PROPERTIES, TELEVISIONS, slow))
            .withMessageContaining("must together be below");
    }

    private static TreadmillProperties withTelevision(final int television) {
        return new TreadmillProperties(ADDRESS, 20.0, Duration.ofMinutes(3), television, "HDMI_2",
            Duration.ofMinutes(5), 8.0, 3);
    }
}

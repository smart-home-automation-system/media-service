package cloud.cholewa.media.television;

import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.amplifier.HouseholdMembers;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.error.AmplifierException;
import cloud.cholewa.media.error.TelevisionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-537: the television, then the member, then the command - once; on of the LG is the wake, waited for by the
//readings; the Samsung takes on and off over IP Control (HAS-578), never its input
class TelevisionCommandServiceTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 18, 0, 0);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Television LG =
        new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, "localhost:1", "00".repeat(32), "key", null, TIMEOUT);
    private static final Television SAMSUNG =
        new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "localhost:1", null, null, null, TIMEOUT);

    private final HouseholdMembers householdMembers = mock(HouseholdMembers.class);
    private final TelevisionClient televisionClient = mock(TelevisionClient.class);
    private final SamsungTelevisionCommands samsungCommands = mock(SamsungTelevisionCommands.class);
    private final TelevisionWake televisionWake = mock(TelevisionWake.class);
    private final WakeWatch wakeWatch = mock(WakeWatch.class);
    private final Clock clock = Clock.fixed(AT.atZone(ZONE).toInstant(), ZONE);
    private TelevisionCommandService sut;

    @BeforeEach
    void setUp() {
        when(householdMembers.known("anna")).thenReturn(Mono.just("Anna"));
        sut = new TelevisionCommandService(new TelevisionProperties(List.of(LG, SAMSUNG)), householdMembers,
            televisionClient, samsungCommands, televisionWake, wakeWatch, clock);
    }

    @Test
    void should_switch_on_by_the_wake_and_wait_for_it() {
        when(televisionWake.wake()).thenReturn(Mono.empty());

        sut.power(1, true, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(televisionWake).wake();
        verify(wakeWatch).woken(LG, AT.atZone(ZONE).toInstant());
        verifyNoInteractions(televisionClient);
    }

    //a wake that did not go out is not waited for
    @Test
    void should_not_wait_for_a_wake_that_failed() {
        when(televisionWake.wake()).thenReturn(Mono.error(new TelevisionException.WakeFailed("amx-service answered 502")));

        sut.power(1, true, "dashboard", "anna").as(StepVerifier::create)
            .expectError(TelevisionException.WakeFailed.class)
            .verify();

        verifyNoInteractions(wakeWatch);
    }

    @Test
    void should_switch_off_over_ssap() {
        when(televisionClient.turnOff(LG)).thenReturn(Mono.empty());

        sut.power(1, false, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(televisionClient).turnOff(LG);
        verifyNoInteractions(televisionWake, wakeWatch, samsungCommands);
    }

    @Test
    void should_switch_the_input_over_ssap() {
        when(televisionClient.switchInput(LG, "HDMI_2")).thenReturn(Mono.empty());

        sut.input(1, "HDMI_2", "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(televisionClient).switchInput(LG, "HDMI_2");
    }

    @Test
    void should_pass_on_a_refusal_of_the_television() {
        when(televisionClient.turnOff(LG)).thenReturn(Mono.error(new TelevisionException.Unavailable("not reached")));

        sut.power(1, false, "dashboard", "anna").as(StepVerifier::create)
            .expectError(TelevisionException.Unavailable.class)
            .verify();
    }

    //HAS-578: the Samsung answers in standby - on and off over IP Control, no wake and nothing waited for
    @Test
    void should_switch_the_samsung_on_over_ip_control() {
        when(samsungCommands.power(SAMSUNG, true)).thenReturn(Mono.empty());

        sut.power(2, true, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(samsungCommands).power(SAMSUNG, true);
        verifyNoInteractions(televisionClient, televisionWake, wakeWatch);
    }

    @Test
    void should_switch_the_samsung_off_over_ip_control() {
        when(samsungCommands.power(SAMSUNG, false)).thenReturn(Mono.empty());

        sut.power(2, false, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(samsungCommands).power(SAMSUNG, false);
        verifyNoInteractions(televisionClient, televisionWake, wakeWatch);
    }

    @Test
    void should_pass_on_a_lost_pairing_of_the_samsung() {
        when(samsungCommands.power(SAMSUNG, false))
            .thenReturn(Mono.error(new TelevisionException.PairingLost("token refused")));

        sut.power(2, false, "dashboard", "anna").as(StepVerifier::create)
            .expectError(TelevisionException.PairingLost.class)
            .verify();
    }

    //IP Control has no input switch
    @Test
    void should_refuse_the_input_of_the_samsung() {
        sut.input(2, "HDMI_2", "dashboard", "anna").as(StepVerifier::create)
            .expectErrorSatisfies(e -> assertThat(e)
                .isInstanceOf(TelevisionException.CommandNotSupported.class)
                .hasMessage("The samsung sanctum television does not take this command"))
            .verify();

        verifyNoInteractions(householdMembers, televisionClient, samsungCommands, televisionWake);
    }

    @Test
    void should_refuse_a_television_that_is_not_configured() {
        sut.input(9, "HDMI_2", "dashboard", "anna").as(StepVerifier::create)
            .expectError(TelevisionException.UnknownTelevision.class)
            .verify();

        verifyNoInteractions(householdMembers, televisionClient);
    }

    @Test
    void should_send_nothing_for_an_unknown_member() {
        when(householdMembers.known("ola")).thenReturn(Mono.error(new AmplifierException.UnknownMember("ola")));

        sut.power(1, true, "dashboard", "ola").as(StepVerifier::create)
            .expectError(AmplifierException.UnknownMember.class)
            .verify();

        verifyNoInteractions(televisionClient, televisionWake, wakeWatch);
    }

    //the master wakes one television by its MAC: a second LG would be woken by the wake of the first
    @Test
    void should_refuse_two_lg_televisions_at_the_start() {
        final Television another =
            new Television(3, TelevisionVendor.LG, RoomName.SANCTUM, "localhost:1", "00".repeat(32), "key", null, TIMEOUT);
        final TelevisionProperties properties = new TelevisionProperties(List.of(LG, another));

        assertThatIllegalStateException()
            .isThrownBy(() -> new TelevisionCommandService(properties, householdMembers, televisionClient,
                samsungCommands, televisionWake, wakeWatch, clock))
            .withMessageContaining("wakes one television");
        verifyNoInteractions(televisionWake);
        verify(householdMembers, never()).known(any());
    }
}

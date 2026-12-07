package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.AmplifiersProperties;
import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.config.AmplifiersProperties.AmplifierVendor;
import cloud.cholewa.media.error.AmplifierException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

//HAS-579: the amplifier, then the member, then the command - once; the reads leave out a state not known
class AmplifierPowerServiceTest {

    private static final Amplifier DENON = new Amplifier(1, AmplifierVendor.DENON, "localhost:1", Duration.ofSeconds(5));
    private static final Amplifier SECOND = new Amplifier(2, AmplifierVendor.DENON, "localhost:2", Duration.ofSeconds(5));

    private final HouseholdMembers householdMembers = mock(HouseholdMembers.class);
    private final DenonClient denonClient = mock(DenonClient.class);
    private AmplifierPowerService sut;

    @BeforeEach
    void setUp() {
        when(householdMembers.known("anna")).thenReturn(Mono.just("Anna"));
        sut = new AmplifierPowerService(new AmplifiersProperties(List.of(DENON, SECOND)), householdMembers, denonClient);
    }

    @Test
    void should_switch_off_once() {
        when(denonClient.power(DENON, false)).thenReturn(Mono.empty());

        sut.power(1, false, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(denonClient).power(DENON, false);
    }

    @Test
    void should_switch_on() {
        when(denonClient.power(DENON, true)).thenReturn(Mono.empty());

        sut.power(1, true, "dashboard", "anna").as(StepVerifier::create).verifyComplete();

        verify(denonClient).power(DENON, true);
    }

    //the amplifier first: an unknown id asks neither the registry nor an amplifier
    @Test
    void should_refuse_an_unknown_amplifier_before_the_member() {
        sut.power(9, false, "dashboard", "anna").as(StepVerifier::create)
            .verifyError(AmplifierException.UnknownAmplifier.class);

        verifyNoInteractions(householdMembers, denonClient);
    }

    @Test
    void should_send_nothing_for_an_unknown_member() {
        when(householdMembers.known("ola")).thenReturn(Mono.error(new AmplifierException.UnknownMember("ola")));

        sut.power(1, false, "dashboard", "ola").as(StepVerifier::create)
            .verifyError(AmplifierException.UnknownMember.class);

        verify(denonClient, never()).power(any(), anyBoolean());
    }

    @Test
    void should_pass_a_refusal_of_the_amplifier_on() {
        when(denonClient.power(DENON, false)).thenReturn(Mono.error(new AmplifierException.Timeout("no answer")));

        sut.power(1, false, "dashboard", "anna").as(StepVerifier::create)
            .verifyError(AmplifierException.Timeout.class);
    }

    //every amplifier in the order of the list; a state not known is left out, never off
    @Test
    void should_read_every_amplifier_in_its_order() {
        when(denonClient.read(DENON)).thenReturn(Mono.just(AmplifierPower.OFF));
        when(denonClient.read(SECOND)).thenReturn(Mono.empty());

        sut.amplifiers().as(StepVerifier::create)
            .expectNext(new AmplifierResponse(1, "denon", "off"))
            .expectNext(new AmplifierResponse(2, "denon", null))
            .verifyComplete();
    }
}

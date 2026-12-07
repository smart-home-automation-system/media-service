package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.config.AmplifiersProperties.AmplifierVendor;
import cloud.cholewa.media.error.AmplifierException;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DelimiterBasedFrameDecoder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.NettyInbound;
import reactor.netty.NettyOutbound;
import reactor.netty.tcp.TcpServer;
import reactor.test.StepVerifier;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-579: the Denon over its telnet control protocol, against a fake receiver that answers the lines it is sent as the
//real one does (HAS-576) - lines ending in CR, every change to every client, the answer among other lines
class DenonClientTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(2);

    private final List<String> received = new CopyOnWriteArrayList<>();
    private final DenonClient client = new DenonClient(DenonClient.TELNET_PORT);
    private DisposableServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.disposeNow();
        }
    }

    //a receiver that answers each line it gets with the lines of the map (none for a line not in it)
    private Amplifier receiverAnswering(final Map<String, List<String>> answers) {
        return receiver((inbound, outbound) -> answerEach(inbound, outbound, answers));
    }

    private Mono<Void> answerEach(final NettyInbound inbound, final NettyOutbound outbound,
                                  final Map<String, List<String>> answers) {
        return inbound.receive().asString(StandardCharsets.US_ASCII)
            .doOnNext(received::add)
            .concatMap(line -> answer(outbound, answers.getOrDefault(line, List.of())))
            .then();
    }

    //a receiver that closes the connection once it got the first line
    private static Mono<Void> closeAfterTheFirstLine(final NettyInbound inbound) {
        return inbound.receive().next().then();
    }

    private static Mono<Void> answer(final NettyOutbound outbound, final List<String> lines) {
        return outbound.sendString(Flux.fromIterable(lines).map(line -> line + "\r")).then();
    }

    private Amplifier receiver(final BiFunction<NettyInbound, NettyOutbound, Mono<Void>> handler) {
        server = TcpServer.create()
            .host("localhost")
            .port(0)
            .doOnConnection(connection -> connection.addHandlerLast(
                new DelimiterBasedFrameDecoder(1024, Unpooled.copiedBuffer("\r", StandardCharsets.US_ASCII))))
            .handle(handler)
            .bindNow();
        return new Amplifier(1, AmplifierVendor.DENON, "localhost:" + server.port(), TIMEOUT);
    }

    private static Amplifier nothingListening() {
        return new Amplifier(1, AmplifierVendor.DENON, "localhost:1", TIMEOUT);
    }

    @Test
    void should_read_on_among_other_lines() {
        final Amplifier amplifier = receiverAnswering(Map.of("PW?", List.of("MV565", "SITV", "PWON")));

        client.read(amplifier)
            .as(StepVerifier::create)
            .expectNext(AmplifierPower.ON)
            .verifyComplete();
        assertThat(received).containsExactly("PW?");
    }

    //an address without a port is reached on the telnet port of the receiver
    @Test
    void should_take_the_telnet_port_when_the_address_gives_none() {
        receiverAnswering(Map.of("PW?", List.of("PWON")));
        final DenonClient onItsPort = new DenonClient(server.port());

        onItsPort.read(new Amplifier(1, AmplifierVendor.DENON, "localhost", TIMEOUT))
            .as(StepVerifier::create)
            .expectNext(AmplifierPower.ON)
            .verifyComplete();
    }

    @Test
    void should_read_standby_as_off() {
        final Amplifier amplifier = receiverAnswering(Map.of("PW?", List.of("PWSTANDBY")));

        client.read(amplifier)
            .as(StepVerifier::create)
            .expectNext(AmplifierPower.OFF)
            .verifyComplete();
    }

    //missing is never off
    @Test
    void should_not_know_the_state_of_a_receiver_that_does_not_answer() {
        final Amplifier amplifier = receiverAnswering(Map.of());

        client.read(amplifier)
            .as(StepVerifier::create)
            .verifyComplete();
    }

    @Test
    void should_not_know_the_state_of_a_receiver_not_reached() {
        client.read(nothingListening())
            .as(StepVerifier::create)
            .verifyComplete();
    }

    @Test
    void should_not_know_the_state_when_the_connection_closes_before_an_answer() {
        final Amplifier amplifier = receiver((inbound, outbound) -> closeAfterTheFirstLine(inbound));

        client.read(amplifier)
            .as(StepVerifier::create)
            .verifyComplete();
    }

    //the answers the real receiver gave to PWSTANDBY on 2026-12-05
    @Test
    void should_switch_into_standby_once() {
        final Amplifier amplifier = receiverAnswering(Map.of("PWSTANDBY", List.of("PWSTANDBY", "ZMOFF", "BTTX OFF")));

        client.power(amplifier, false)
            .as(StepVerifier::create)
            .verifyComplete();
        assertThat(received).containsExactly("PWSTANDBY");
    }

    //the answers the real receiver gave to PWON on 2026-12-05 - the power line comes after others
    @Test
    void should_switch_on_once() {
        final Amplifier amplifier = receiverAnswering(Map.of("PWON", List.of("ZMON", "SLPOFF", "PWON", "OPSMLALL")));

        client.power(amplifier, true)
            .as(StepVerifier::create)
            .verifyComplete();
        assertThat(received).containsExactly("PWON");
    }

    //a receiver already on may not echo PWON: its state is asked after a second, the command is not sent again
    @Test
    void should_ask_the_state_when_the_command_is_not_echoed() {
        final Amplifier amplifier = receiverAnswering(Map.of("PW?", List.of("PWON")));

        client.power(amplifier, true)
            .as(StepVerifier::create)
            .verifyComplete();
        assertThat(received).containsExactly("PWON", "PW?");
    }

    //a receiver coming out of standby may still answer the query with standby before its PWON - no answer to the command
    @Test
    void should_wait_past_the_other_state_for_the_one_sent() {
        final Amplifier amplifier = receiverAnswering(Map.of("PW?", List.of("PWSTANDBY", "ZMON", "PWON")));

        client.power(amplifier, true)
            .as(StepVerifier::create)
            .verifyComplete();
        assertThat(received).containsExactly("PWON", "PW?");
    }

    //the other state alone, until the timeout: the command may still be carried out
    @Test
    void should_time_out_when_only_the_other_state_is_answered() {
        final Amplifier amplifier = receiverAnswering(Map.of("PW?", List.of("PWSTANDBY")));

        client.power(amplifier, true)
            .as(StepVerifier::create)
            .verifyError(AmplifierException.Timeout.class);
        assertThat(received).containsExactly("PWON", "PW?");
    }

    @Test
    void should_time_out_when_no_power_line_comes() {
        final Amplifier amplifier = receiverAnswering(Map.of("PWSTANDBY", List.of("ZMOFF")));

        client.power(amplifier, false)
            .as(StepVerifier::create)
            .verifyError(AmplifierException.Timeout.class);
        assertThat(received).containsExactly("PWSTANDBY", "PW?");
    }

    @Test
    void should_refuse_when_the_connection_closes_before_an_answer() {
        final Amplifier amplifier = receiver((inbound, outbound) -> closeAfterTheFirstLine(inbound));

        client.power(amplifier, false)
            .as(StepVerifier::create)
            .verifyError(AmplifierException.Refused.class);
    }

    @Test
    void should_tell_a_receiver_not_reached_apart() {
        client.power(nothingListening(), false)
            .as(StepVerifier::create)
            .verifyError(AmplifierException.Unavailable.class);
    }
}

package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.error.AmplifierException;
import cloud.cholewa.media.television.NoConnection;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelOption;
import io.netty.handler.codec.DelimiterBasedFrameDecoder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.Connection;
import reactor.netty.tcp.TcpClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

//The Denon AV receiver (HAS-579) over its telnet control protocol on port 23 - probed in HAS-576 (deployment-tools
//scripts/media/denon-amplifier.md): lines ending in CR, PWON and PWSTANDBY switch it, PW? asks its state, and with
//Network Control "Always On" it answers in standby too. Telnet is a stream of every change, not request and answer: every
//connected client gets every line (MV565, SITV, ZMON...), so the answer is the first line after what was sent that
//answers it - any power line for a reading, the line of the state sent for a command. One short session on a new
//connection per reading or command
@Slf4j
@Component
public class DenonClient {

    static final int TELNET_PORT = 23;
    static final String POWER_ON = "PWON";
    static final String STANDBY = "PWSTANDBY";
    static final String QUERY = "PW?";

    private static final Set<String> POWER_LINES = Set.of(POWER_ON, STANDBY);
    private static final String CR = "\r";
    //the list of the surround modes the receiver sends after PWON is the longest line seen
    private static final int MAX_LINE = 1024;

    private final int defaultPort;

    @Autowired
    public DenonClient() {
        this(TELNET_PORT);
    }

    //the telnet port is fixed on the receiver; another one only for a fake receiver in the tests
    DenonClient(final int defaultPort) {
        this.defaultPort = defaultPort;
    }

    //the state of the receiver - empty when it is not known (not reached, no answer in time, the connection closed):
    //never read as off. Never an error
    public Mono<AmplifierPower> read(final Amplifier amplifier) {
        return exchange(amplifier, Flux.just(QUERY), POWER_LINES::contains)
            .map(line -> POWER_ON.equals(line) ? AmplifierPower.ON : AmplifierPower.OFF)
            .onErrorResume(failure -> unknown(amplifier, failure));
    }

    //switches the receiver on (PWON) or into standby (PWSTANDBY), sent once and never retried; completes once it sent the
    //line of the state it was sent. A receiver already in that state may not echo the command, so its state is asked
    //after QUERY_AFTER. The other state on the way is no answer: a receiver coming out of standby may still answer the
    //query with PWSTANDBY before its PWON, and every client gets the changes another client caused. Fails with
    //Unavailable (not reached - nothing was sent), Timeout (connected, the state not answered in time - it may have been
    //carried out) or Refused (the connection closed before an answer)
    public Mono<Void> power(final Amplifier amplifier, final boolean on) {
        final String command = on ? POWER_ON : STANDBY;
        return exchange(amplifier, Flux.concat(Mono.just(command), Mono.just(QUERY).delayElement(Amplifier.QUERY_AFTER)),
                command::equals)
            .switchIfEmpty(Mono.error(() -> new AmplifierException.Refused("The connection closed before an answer")))
            .then()
            .onErrorMap(failure -> judged(amplifier, command, failure));
    }

    //the first line the receiver sends after the lines were written that is an answer, or empty once the connection
    //closed; the timeout counts from the connection - the connection has a timeout of its own
    private Mono<String> exchange(final Amplifier amplifier, final Flux<String> lines, final Predicate<String> answers) {
        return Mono.usingWhen(
            connect(amplifier),
            connection -> firstAnswer(connection, lines, answers, amplifier.timeout()),
            connection -> Mono.fromRunnable(connection::dispose));
    }

    private Mono<? extends Connection> connect(final Amplifier amplifier) {
        final URI address = URI.create("telnet://" + amplifier.address());
        return TcpClient.newConnection()
            .host(address.getHost())
            .port(address.getPort() < 0 ? defaultPort : address.getPort())
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) amplifier.timeout().toMillis())
            .doOnConnected(connection -> connection.addHandlerLast(
                new DelimiterBasedFrameDecoder(MAX_LINE, Unpooled.copiedBuffer(CR, StandardCharsets.US_ASCII))))
            .connect();
    }

    //the lines are written while the answer is awaited: the answer of the first one may come before the second is sent
    private static Mono<String> firstAnswer(final Connection connection, final Flux<String> lines,
                                            final Predicate<String> answers, final Duration timeout) {
        final Mono<String> answer = connection.inbound().receive().asString(StandardCharsets.US_ASCII)
            .map(String::trim)
            .filter(answers)
            .next();
        final Mono<String> sending = connection.outbound()
            .sendString(lines.map(line -> line + CR), StandardCharsets.US_ASCII)
            .then()
            .then(Mono.empty());
        return Flux.merge(answer, sending)
            .next()
            .timeout(timeout);
    }

    //a reading polled by the dashboard, so never a WARN that would repeat with every poll: not reached is DEBUG, reached
    //and not answered INFO
    private static Mono<AmplifierPower> unknown(final Amplifier amplifier, final Throwable failure) {
        if (NoConnection.causedBy(failure)) {
            log.debug("{} could not be reached, its state is not known: {}", amplifier, failure.toString());
        } else {
            log.info("{} did not answer its state: {}", amplifier, failure.toString());
        }
        return Mono.empty();
    }

    //every failed command is a WARN: with Network Control "Always On" the receiver is reached in standby too
    private static AmplifierException judged(final Amplifier amplifier, final String command, final Throwable failure) {
        if (failure instanceof AmplifierException.Refused refused) {
            log.warn("{} did not carry out {}: {}", amplifier, command, refused.getMessage());
            return refused;
        }
        if (failure instanceof TimeoutException) {
            log.warn("{} did not answer {} in time - it may have been carried out", amplifier, command);
            return new AmplifierException.Timeout("The amplifier did not answer in time; the command may have been "
                + "carried out");
        }
        if (NoConnection.causedBy(failure)) {
            log.warn("{} could not be reached, {} not sent: {}", amplifier, command, failure.toString());
            return new AmplifierException.Unavailable("The amplifier could not be reached; nothing was sent");
        }
        log.warn("{} did not carry out {}: {}", amplifier, command, failure.toString());
        return new AmplifierException.Refused("The amplifier did not carry out the command");
    }
}

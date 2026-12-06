package cloud.cholewa.media.television;

import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.error.TelevisionException;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.ssl.SslHandshakeTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.util.Map;
import java.util.stream.Collectors;

//The commands to the Samsung television of the sanctum (HAS-578) over Samsung IP Control - HTTPS JSON-RPC 2.0 on port
//1516 with a self-signed certificate, paired in HAS-577 (deployment-tools scripts/media/samsung-monitor.md); the
//remote-control WebSocket on 8002 refuses a client from another subnet. One POST of powerControl per command with the
//token of the pairing, sent once and never retried; powerOn and powerOff are two commands, not a toggle, and the
//television takes powerOn from standby. Accept: application/json is required - without it the television answers 400
//even with a valid token; it reads header names case-sensitively and answers the host and content-length reactor-netty
//writes with 400 as well (seen on 2026-12-06), so CapitalisedHeaders renames them Host and Content-Length. A wrong or
//revoked token is answered HTTP 200 {"code":-32700,"message":"Parse error"} - TELEVISION_PAIRING_LOST. Whether the
//television came up or went down is told by the next readings of the tracker
@Slf4j
@Component
public class SamsungTelevisionCommands {

    static final int IP_CONTROL_PORT = 1516;
    static final int PARSE_ERROR = -32700;
    static final String POWER_ON = "powerOn";
    static final String POWER_OFF = "powerOff";

    private final Map<Integer, WebClient> clients;
    private final JsonMapper jsonMapper;

    @Autowired
    public SamsungTelevisionCommands(
        final TelevisionProperties properties,
        final WebClient.Builder webClientBuilder,
        final JsonMapper jsonMapper
    ) {
        this(properties, webClientBuilder, jsonMapper, IP_CONTROL_PORT);
    }

    //the port of IP Control is fixed on the television; another one only for a fake television in the tests
    SamsungTelevisionCommands(
        final TelevisionProperties properties,
        final WebClient.Builder webClientBuilder,
        final JsonMapper jsonMapper,
        final int port
    ) {
        this.clients = properties.televisions().stream()
            .filter(television -> television.vendor() == TelevisionVendor.SAMSUNG)
            .collect(Collectors.toUnmodifiableMap(Television::id,
                television -> clientOf(webClientBuilder, television, port)));
        this.jsonMapper = jsonMapper;
    }

    //switches the television on or off; completes once it answered the command it was sent. Fails with Unavailable (not
    //reached - nothing was sent), Timeout (reached, no answer in time - it may have been carried out), PairingLost (the
    //token refused) or Refused (any other answer, a socket closed before the answer, a certificate not the pinned one)
    public Mono<Void> power(final Television television, final boolean on) {
        final String power = on ? POWER_ON : POWER_OFF;
        return Mono.justOrEmpty(clients.get(television.id()))
            .switchIfEmpty(Mono.error(() -> new IllegalStateException(television + " is not a configured samsung")))
            .flatMap(client -> powerControl(client, television, power))
            .switchIfEmpty(Mono.error(() -> new MalformedAnswer("The television answered no body")))
            .doOnNext(answer -> checkAnswer(jsonMapper, answer, power))
            .then()
            .onErrorMap(failure -> judged(television, power, failure));
    }

    private Mono<String> powerControl(final WebClient client, final Television television, final String power) {
        return client.post()
            .uri("/")
            .contentType(MediaType.APPLICATION_JSON)
            .accept(MediaType.APPLICATION_JSON)
            .bodyValue(jsonMapper.writeValueAsString(callOf(television.token(), power)))
            .retrieve()
            .bodyToMono(String.class);
    }

    //the token travels in the body: never logged - the Logbook lines mask AccessToken (logbook.obfuscate.json-body-fields)
    static Map<String, Object> callOf(final String token, final String power) {
        return Map.of(
            "jsonrpc", "2.0",
            "id", 1,
            "method", "powerControl",
            "params", Map.of("AccessToken", token, "power", power));
    }

    //the answer carried out: {"result":{"power":"<the command>"}}; -32700 is the token refused; anything else is not the
    //model. Read as text first - whatever content type the television gives its answer
    static void checkAnswer(final JsonMapper jsonMapper, final String body, final String power) {
        final JsonNode answer = jsonMapper.readTree(body);
        final JsonNode code = answer.path("code");
        if (code.isNumber() && code.intValue() == PARSE_ERROR) {
            throw new TelevisionException.PairingLost("The television refused the token of its pairing");
        }
        final JsonNode carriedOut = answer.path("result").path("power");
        if (!carriedOut.isString() || !power.equals(carriedOut.stringValue())) {
            throw new MalformedAnswer("The answer is not the carried out " + power + ": " + answer);
        }
    }

    //not reached - DEBUG, nothing was sent (a Samsung without power or off the network); reached and unanswered in time,
    //the token refused or anything else - WARN
    private static TelevisionException judged(final Television television, final String power, final Throwable failure) {
        if (failure instanceof TelevisionException.PairingLost pairingLost) {
            log.warn("{} refused the token of its IP Control pairing, {} not carried out - pair it again and replace the "
                + "secret", television, power);
            return pairingLost;
        }
        if (NoConnection.causedBy(failure, ReadTimeoutException.class)) {
            log.warn("{} did not answer {} in time - it may have been carried out", television, power);
            return new TelevisionException.Timeout("The television did not answer in time; the command may have been "
                + "carried out");
        }
        //a television that took the connection but never finished the handshake was sent nothing either
        if (NoConnection.causedBy(failure) || NoConnection.causedBy(failure, SslHandshakeTimeoutException.class)) {
            log.debug("{} could not be reached, {} not sent: {}", television, power, failure.toString());
            return new TelevisionException.Unavailable("The television could not be reached; nothing was sent");
        }
        log.warn("{} did not carry out {}: {}", television, power, failure.toString());
        return new TelevisionException.Refused("The television did not carry out the command");
    }

    //the address is the host with an optional port of the REST reading (HAS-542); IP Control has a port of its own
    static URI uriOf(final String address, final int port) {
        return UriComponentsBuilder.newInstance()
            .scheme("https")
            .host(URI.create("http://" + address + "/").getHost())
            .port(port)
            .build()
            .toUri();
    }

    //A client of the injected builder (traced, logged by Logbook with the token masked) per television, on a new
    //connection per command - a command now and then has nothing to pool. TLS pinned by the fingerprint (PinnedTls - the
    //certificate names "Samsung IP Control G2", not the address). The connect, the handshake and the response timeout are
    //all the timeout of the television: a connection that was not made sent nothing, an answer that did not come may follow
    //a command carried out. Every connection gets CapitalisedHeaders in front of the HTTP encoder
    private static WebClient clientOf(final WebClient.Builder webClientBuilder, final Television television, final int port) {
        final HttpClient httpClient =
            PinnedTls.secured(HttpClient.newConnection(), television.fingerprint(), television.timeout())
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) television.timeout().toMillis())
            .responseTimeout(television.timeout())
            .doOnConnected(connection -> connection.addHandlerLast(new CapitalisedHeaders()));
        return webClientBuilder.clone()
            .clientConnector(new ReactorClientHttpConnector(httpClient))
            .baseUrl(uriOf(television.address(), port).toString())
            .build();
    }

    //The television reads header names case-sensitively (HTTP names are case-insensitive, its server is not):
    //reactor-netty writes host and content-length, and either one is answered 400 as if the request had none (probed on
    //2026-12-06 - the other names it writes in lower case, user-agent and traceparent, the television ignores). Written
    //right before the HTTP encoder, after every header was set, it keeps the values and only renames those two
    static final class CapitalisedHeaders extends ChannelOutboundHandlerAdapter {

        static final Map<CharSequence, String> NAMES = Map.of(
            HttpHeaderNames.HOST, "Host",
            HttpHeaderNames.CONTENT_LENGTH, "Content-Length");

        @Override
        public void write(final ChannelHandlerContext context, final Object message, final ChannelPromise promise) {
            if (message instanceof HttpRequest request) {
                NAMES.forEach((name, exact) -> rename(request.headers(), name, exact));
            }
            context.write(message, promise);
        }

        private static void rename(final HttpHeaders headers, final CharSequence name, final String exact) {
            final String value = headers.get(name);
            if (value != null) {
                headers.remove(name).add(exact, value);
            }
        }
    }

    //the television answered, but not the model: the command was not carried out as far as the service can tell
    static final class MalformedAnswer extends RuntimeException {
        MalformedAnswer(final String message) {
            super(message);
        }
    }
}

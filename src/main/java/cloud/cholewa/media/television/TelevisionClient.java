package cloud.cholewa.media.television;

import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import io.netty.channel.ChannelOption;
import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.util.FingerprintTrustManagerFactory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

//The client of the LG webOS television over SSAP (HAS-533): one short session per reading - connect over TLS pinned by
//the fingerprint of its self-signed certificate, register with the stored client key, read the power state and, while
//on, the application in front (the HDMI input), close. The television answers nothing in standby, so no connection or
//no answer in time is "off"; a television reached that could not be read is a failed reading (WARN), never "off"
@Slf4j
@Component
public class TelevisionClient implements TelevisionReader {

    static final int SSAP_PORT = 3001;
    static final String POWER_STATE = "ssap://com.webos.service.tvpower/power/getPowerState";
    static final String FOREGROUND_APP = "ssap://com.webos.applicationManager/getForegroundAppInfo";

    //"Active" while on (HAS-532); "Screen Off" is a television that is on with its picture switched off. Anything else
    //("Active Standby" in the seconds before it falls silent, "Suspend", "Power Off") is off
    static final Set<String> ON_STATES = Set.of("Active", "Screen Off");

    private static final Pattern HDMI_APP = Pattern.compile("com\\.webos\\.app\\.hdmi(\\d+)");
    private static final List<Class<? extends Throwable>> NO_CONNECTION = List.of(
        ConnectException.class, ConnectTimeoutException.class, NoRouteToHostException.class, UnknownHostException.class);

    private final JsonMapper jsonMapper;
    private final LgRegistration registration;
    private final Map<Integer, ReactorNettyWebSocketClient> sockets;

    public TelevisionClient(final TelevisionProperties properties, final JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        this.registration = new LgRegistration(jsonMapper);
        this.sockets = properties.televisions().stream()
            .filter(television -> television.vendor() == TelevisionVendor.LG)
            .collect(Collectors.toUnmodifiableMap(Television::id, TelevisionClient::socketOf));
    }

    @Override
    public TelevisionVendor vendor() {
        return TelevisionVendor.LG;
    }

    @Override
    public Mono<TelevisionReading> read(final Television television) {
        return Mono.defer(() -> readOnce(television, new Attempt<>()));
    }

    private Mono<TelevisionReading> readOnce(final Television television, final Attempt<TelevisionReading> attempt) {
        return session(television, attempt, this::reading)
            .timeout(television.timeout())
            .doOnNext(reading -> log.debug("{} read {}", television, reading))
            .onErrorResume(failure -> Mono.just(judged(television, attempt.connected.get(), failure)));
    }

    //one session on a new connection; the handler keeps the value of the conversation, the session completes without it
    private <T> Mono<T> session(
        final Television television,
        final Attempt<T> attempt,
        final Function<SsapSession, Mono<T>> conversation
    ) {
        return Mono.justOrEmpty(sockets.get(television.id()))
            .switchIfEmpty(Mono.error(() -> new IllegalStateException(television + " is not a configured lg television")))
            .flatMap(socket -> execute(socket, television, attempt, conversation))
            .then(Mono.fromSupplier(attempt.value::get))
            .switchIfEmpty(Mono.error(() -> new SsapException.Closed("The television closed the socket")));
    }

    private <T> Mono<Void> execute(
        final ReactorNettyWebSocketClient socket,
        final Television television,
        final Attempt<T> attempt,
        final Function<SsapSession, Mono<T>> conversation
    ) {
        return socket.execute(uriOf(television.address()), session -> converse(session, television, attempt, conversation));
    }

    //the WebSocket is open: from here a television that falls silent is no longer one that could not be reached
    private <T> Mono<Void> converse(
        final WebSocketSession session,
        final Television television,
        final Attempt<T> attempt,
        final Function<SsapSession, Mono<T>> conversation
    ) {
        attempt.connected.set(true);
        return new SsapSession(session, jsonMapper)
            .converse(ssap -> registered(ssap, television, conversation))
            .doOnNext(attempt.value::set)
            .then();
    }

    private <T> Mono<T> registered(
        final SsapSession ssap,
        final Television television,
        final Function<SsapSession, Mono<T>> conversation
    ) {
        return ssap.register(registration.payload(jsonMapper, television.clientKey()))
            .then(conversation.apply(ssap));
    }

    private Mono<TelevisionReading> reading(final SsapSession ssap) {
        return ssap.request(POWER_STATE)
            .map(payload -> field(payload, "state", POWER_STATE))
            .filter(ON_STATES::contains)
            .flatMap(on -> ssap.request(FOREGROUND_APP))
            .map(payload -> TelevisionReading.on(inputOf(field(payload, "appId", FOREGROUND_APP))))
            .defaultIfEmpty(TelevisionReading.off());
    }

    private static String field(final JsonNode payload, final String name, final String uri) {
        final JsonNode field = payload.path(name);
        if (!field.isString() || field.stringValue().isBlank()) {
            throw new SsapException.Malformed("The answer to " + uri + " has no " + name);
        }
        return field.stringValue();
    }

    //the input on screen is the application of that input - the application of the second HDMI input is read as HDMI_2,
    //the name switchInput takes; any other application is answered by its id
    static String inputOf(final String appId) {
        final Matcher hdmi = HDMI_APP.matcher(appId);
        return hdmi.matches() ? "HDMI_" + hdmi.group(1) : appId;
    }

    //a television that cannot be reached is the usual off - DEBUG; one that opened the WebSocket and fell silent is off
    //too, but rare enough to be told - INFO
    private static TelevisionReading judged(
        final Television television,
        final boolean connected,
        final Throwable failure
    ) {
        if (failure instanceof TimeoutException && connected) {
            log.info("{} did not answer in time - read as off", television);
            return TelevisionReading.off();
        }
        if (failure instanceof TimeoutException) {
            log.debug("{} could not be reached in time - read as off", television);
            return TelevisionReading.off();
        }
        if (causedBy(failure, NO_CONNECTION)) {
            log.debug("{} could not be reached - read as off: {}", television, failure.toString());
            return TelevisionReading.off();
        }
        log.warn("{} could not be read: {}", television, failure.toString());
        return TelevisionReading.failed();
    }

    private static boolean causedBy(final Throwable failure, final List<Class<? extends Throwable>> types) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            final Throwable current = cause;
            if (types.stream().anyMatch(type -> type.isInstance(current))) {
                return true;
            }
        }
        return false;
    }

    //the address is a host with an optional port; without one the SSAP port of TLS
    static URI uriOf(final String address) {
        final URI parsed = URI.create("wss://" + address + "/");
        return UriComponentsBuilder.newInstance()
            .scheme("wss")
            .host(parsed.getHost())
            .port(parsed.getPort() == -1 ? SSAP_PORT : parsed.getPort())
            .path("/")
            .build()
            .toUri();
    }

    //A new connection per reading, TLS trusting exactly the pinned certificate. The certificate names the television,
    //not the LAN address it is reached by; the pinned fingerprint is a stronger check than the hostname, so hostname
    //verification is off. The connect timeout is the timeout of the reading. The upgrade goes without an Origin header
    //(WithoutOrigin): Netty adds one by itself, and the LG closes the socket on an http(s) Origin before any answer -
    //found by the first real reading on 2026-12-02; the probe of HAS-532 sent none
    private static ReactorNettyWebSocketClient socketOf(final Television television) {
        final SslContext sslContext = sslContextOf(television.fingerprint());
        final HttpClient httpClient = HttpClient.newConnection()
            .secure(spec -> spec.sslContext(sslContext).handlerConfigurator(handler -> {
                final SSLEngine engine = handler.engine();
                final SSLParameters parameters = engine.getSSLParameters();
                //an empty string, not null - the JDK ignores a null here and keeps verifying
                parameters.setEndpointIdentificationAlgorithm("");
                engine.setSSLParameters(parameters);
            }))
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) television.timeout().toMillis())
            .doOnConnected(connection -> connection.addHandlerFirst(WithoutOrigin.NAME, new WithoutOrigin()));
        return new ReactorNettyWebSocketClient(httpClient);
    }

    private static SslContext sslContextOf(final String fingerprint) {
        try {
            return SslContextBuilder.forClient()
                .trustManager(FingerprintTrustManagerFactory.builder("SHA-256").fingerprints(fingerprint).build())
                .build();
        } catch (SSLException e) {
            throw new IllegalStateException("The TLS context of a television could not be built", e);
        }
    }

    //what one reading learned on its way: whether the WebSocket was opened, and the value of the conversation
    private static final class Attempt<T> {
        private final AtomicBoolean connected = new AtomicBoolean();
        private final AtomicReference<T> value = new AtomicReference<>();
    }
}

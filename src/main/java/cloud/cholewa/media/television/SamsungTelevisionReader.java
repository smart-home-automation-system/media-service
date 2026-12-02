package cloud.cholewa.media.television;

import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import io.netty.channel.ChannelOption;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

//The reader of the Samsung television of the sanctum (HAS-542): one GET of its REST API per reading, no pairing and no
//command - the television is only read. Its device.PowerState is "on" while the picture is shown and "standby" once it
//was switched off with the remote; in standby it still answers (six hours of answers every 5 minutes, HAS-532). So a
//television that does not answer at all is not in standby - it has no power or is off the network: a FAILED reading,
//never "off" (missing is never read as off). Not reached - INFO, it is unknown and nothing is wrong with the service;
//reached with an answer that is not the model - WARN
@Slf4j
@Component
public class SamsungTelevisionReader implements TelevisionReader {

    static final int REST_PORT = 8001;
    static final String DEVICE_INFO = "/api/v2/";
    static final String ON = "on";
    static final String STANDBY = "standby";

    private final Map<Integer, WebClient> clients;

    public SamsungTelevisionReader(final TelevisionProperties properties, final WebClient.Builder webClientBuilder) {
        this.clients = properties.televisions().stream()
            .filter(television -> television.vendor() == TelevisionVendor.SAMSUNG)
            .collect(Collectors.toUnmodifiableMap(Television::id, television -> clientOf(webClientBuilder, television)));
    }

    @Override
    public TelevisionVendor vendor() {
        return TelevisionVendor.SAMSUNG;
    }

    @Override
    public Mono<TelevisionReading> read(final Television television) {
        return Mono.justOrEmpty(clients.get(television.id()))
            .switchIfEmpty(Mono.error(() -> new IllegalStateException(television + " is not a configured samsung")))
            .flatMap(SamsungTelevisionReader::deviceInfo)
            .switchIfEmpty(Mono.error(() -> new MalformedAnswer("The television answered no body")))
            .map(SamsungTelevisionReader::readingOf)
            .timeout(television.timeout())
            .doOnNext(reading -> log.debug("{} read {}", television, reading))
            .onErrorResume(failure -> Mono.just(judged(television, failure)));
    }

    private static Mono<JsonNode> deviceInfo(final WebClient client) {
        return client.get()
            .uri(DEVICE_INFO)
            .retrieve()
            .bodyToMono(JsonNode.class);
    }

    //"on" is on (no input: the Samsung is only read and its input is not asked), "standby" is off; anything else - a
    //state this model was never seen to answer, or no state at all ({} decodes into an empty node) - is not the model
    static TelevisionReading readingOf(final JsonNode deviceInfo) {
        final JsonNode state = deviceInfo.path("device").path("PowerState");
        if (state.isString() && ON.equals(state.stringValue())) {
            return TelevisionReading.on(null);
        }
        if (state.isString() && STANDBY.equals(state.stringValue())) {
            return TelevisionReading.off();
        }
        throw new MalformedAnswer("The answer has no known device.PowerState: " + state);
    }

    //a television not reached - no connection, no answer in time - is unknown: INFO. One reached that closed the socket or
    //answered something else than the model - another status, not JSON, an unknown state - WARN
    private static TelevisionReading judged(final Television television, final Throwable failure) {
        if (failure instanceof TimeoutException || NoConnection.causedBy(failure)) {
            log.info("{} could not be reached - the reading failed: {}", television, failure.toString());
            return TelevisionReading.failed();
        }
        log.warn("{} could not be read: {}", television, failure.toString());
        return TelevisionReading.failed();
    }

    //the address is a host with an optional port; without one the REST port of the plain HTTP API
    static URI uriOf(final String address) {
        final URI parsed = URI.create("http://" + address + "/");
        return UriComponentsBuilder.newInstance()
            .scheme("http")
            .host(parsed.getHost())
            .port(parsed.getPort() == -1 ? REST_PORT : parsed.getPort())
            .build()
            .toUri();
    }

    //A client of the injected builder (traced and logged by Logbook) per television, on a new connection per reading:
    //one call every half a minute has nothing to pool, and a pooled connection the television forgot would fail a
    //reading. The connect timeout is the timeout of the reading
    private static WebClient clientOf(final WebClient.Builder webClientBuilder, final Television television) {
        final HttpClient httpClient = HttpClient.newConnection()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) television.timeout().toMillis());
        return webClientBuilder.clone()
            .clientConnector(new ReactorClientHttpConnector(httpClient))
            .baseUrl(uriOf(television.address()).toString())
            .build();
    }

    //the television answered, but not the model: a failed reading, never "off"
    static final class MalformedAnswer extends RuntimeException {
        MalformedAnswer(final String message) {
            super(message);
        }
    }
}

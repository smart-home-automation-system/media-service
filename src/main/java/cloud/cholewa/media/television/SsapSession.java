package cloud.cholewa.media.television;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

//One short SSAP session on an open WebSocket of an LG television (HAS-533): messages sent one after the other, each
//answer matched to its request by the id the television echoes. The socket closing before an answer, or a text that is
//not the model, fails every request still waiting. Never logs what it sends - the registration carries the client key
@Slf4j
final class SsapSession {

    private static final String RETURN_VALUE = "returnValue";

    private final WebSocketSession session;
    private final JsonMapper jsonMapper;
    private final Sinks.Many<String> outbound = Sinks.many().unicast().onBackpressureBuffer();
    private final Map<String, Sinks.One<SsapMessage>> waiting = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger();
    private final AtomicBoolean ended = new AtomicBoolean();

    SsapSession(final WebSocketSession session, final JsonMapper jsonMapper) {
        this.session = session;
        this.jsonMapper = jsonMapper;
    }

    //runs the conversation on the socket and closes it once the conversation has its value; the socket is not waited on
    //to close - a television that never answers the close frame does not hold the reading back
    <T> Mono<T> converse(final Function<SsapSession, Mono<T>> conversation) {
        final Mono<T> io = Mono.when(session.send(outbound.asFlux().map(session::textMessage)), receiving())
            .then(Mono.empty());
        final Mono<T> talk = conversation.apply(this).flatMap(this::closing);
        return Flux.merge(io, talk).next();
    }

    //the registration with the stored client key; anything but "registered" is refused - a key the television does not
    //know is answered with its pairing prompt, which is never waited for
    Mono<SsapMessage> register(final JsonNode payload) {
        return send(SsapMessage.REGISTER, null, payload)
            .filter(answer -> SsapMessage.REGISTERED.equals(answer.type()))
            .switchIfEmpty(Mono.error(() -> new SsapException.Refused("The television refused the registration")));
    }

    //a request without a payload; the payload of its response, refused on an error or returnValue false
    Mono<JsonNode> request(final String uri) {
        return request(uri, null);
    }

    //a request with its payload (switchInput, HAS-537); the payload of its response, refused as above
    Mono<JsonNode> request(final String uri, final JsonNode payload) {
        return send(SsapMessage.REQUEST, uri, payload)
            .flatMap(answer -> responded(uri, answer));
    }

    private static Mono<JsonNode> responded(final String uri, final SsapMessage answer) {
        return Mono.just(answer)
            .filter(SsapSession::accepted)
            .map(SsapMessage::payload)
            .switchIfEmpty(Mono.error(() -> new SsapException.Refused("The television refused " + uri)));
    }

    private static boolean accepted(final SsapMessage answer) {
        return SsapMessage.RESPONSE.equals(answer.type()) && answer.payload() != null && !returnedFalse(answer.payload());
    }

    //a response may carry returnValue; only an explicit false is a refusal
    private static boolean returnedFalse(final JsonNode payload) {
        final JsonNode returnValue = payload.path(RETURN_VALUE);
        return returnValue.isBoolean() && !returnValue.booleanValue();
    }

    private Mono<SsapMessage> send(final String type, final String uri, final JsonNode payload) {
        return Mono.defer(() -> {
            final String id = "media_" + ids.incrementAndGet();
            final Sinks.One<SsapMessage> answer = Sinks.one();
            waiting.put(id, answer);
            //put before the flag is read, and the flag set before the waiting are failed: no request is left waiting
            if (ended.get() && waiting.remove(id) != null) {
                return Mono.error(new SsapException.Closed("The television closed the socket"));
            }
            outbound.emitNext(jsonMapper.writeValueAsString(new SsapMessage(type, id, uri, payload, null)),
                Sinks.EmitFailureHandler.FAIL_FAST);
            return answer.asMono();
        });
    }

    private Mono<Void> receiving() {
        return session.receive()
            .map(WebSocketMessage::getPayloadAsText)
            .doOnNext(this::dispatch)
            .then(Mono.fromRunnable(() -> ended(new SsapException.Closed("The television closed the socket"))));
    }

    private void dispatch(final String text) {
        try {
            final SsapMessage message = jsonMapper.readValue(text, SsapMessage.class);
            final Sinks.One<SsapMessage> answer = message.id() == null ? null : waiting.remove(message.id());
            if (answer == null) {
                log.debug("The television sent a message of type {} nothing waits for", message.type());
                return;
            }
            answer.tryEmitValue(message);
        } catch (JacksonException e) {
            ended(new SsapException.Malformed("The television answered with a message that is not SSAP"));
        }
    }

    //every request still waiting fails, and so does every request sent afterwards
    private void ended(final SsapException failure) {
        ended.set(true);
        waiting.keySet().forEach(id -> fail(id, failure));
    }

    private void fail(final String id, final SsapException failure) {
        final Sinks.One<SsapMessage> answer = waiting.remove(id);
        if (answer != null) {
            answer.tryEmitError(failure);
        }
    }

    private <T> Mono<T> closing(final T value) {
        ended.set(true);
        outbound.tryEmitComplete();
        return session.close().thenReturn(value);
    }
}

package cloud.cholewa.media.amplifier;

import cloud.cholewa.media.config.AmplifiersProperties;
import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.error.AmplifierException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

//The power of the amplifiers (HAS-579): read when asked, and switched on or off by a member. The amplifier first - 404
//UNKNOWN_AMPLIFIER - then the member, found as for the unlock (no role or permission judged, owner 2026-11-27), then the
//command, sent once and never retried. The Denon is the only vendor of the list. Every command is an INFO line with the
//member, the source and the outcome
@Slf4j
@Service
public class AmplifierPowerService {

    private final List<Amplifier> amplifiers;
    private final Map<Integer, Amplifier> byId;
    private final HouseholdMembers householdMembers;
    private final DenonClient denonClient;

    public AmplifierPowerService(
        final AmplifiersProperties properties,
        final HouseholdMembers householdMembers,
        final DenonClient denonClient
    ) {
        this.amplifiers = List.copyOf(properties.amplifiers());
        this.byId = amplifiers.stream().collect(Collectors.toUnmodifiableMap(Amplifier::id, Function.identity()));
        this.householdMembers = householdMembers;
        this.denonClient = denonClient;
    }

    //every amplifier of the list in its order, one read after the other
    public Flux<AmplifierResponse> amplifiers() {
        return Flux.fromIterable(amplifiers)
            .concatMap(this::responseOf);
    }

    public Mono<Void> power(final int id, final boolean on, final String source, final String member) {
        final String what = on ? "switched on" : "switched off";
        return known(id)
            .zipWhen(amplifier -> householdMembers.known(member))
            .flatMap(pressed -> carriedOut(pressed, on, what, source))
            .doOnError(failure -> log.info("The amplifier {} was not {} for {} from the {}: {}", id, what, member, source,
                failure instanceof AmplifierException refused ? refused.getError().name() : failure.toString()));
    }

    private Mono<AmplifierResponse> responseOf(final Amplifier amplifier) {
        return denonClient.read(amplifier)
            .map(power -> AmplifierResponse.of(amplifier, power))
            .defaultIfEmpty(AmplifierResponse.of(amplifier, null));
    }

    private Mono<Amplifier> known(final int id) {
        return Mono.justOrEmpty(byId.get(id))
            .switchIfEmpty(Mono.error(() -> new AmplifierException.UnknownAmplifier(id)));
    }

    private Mono<Void> carriedOut(final Tuple2<Amplifier, String> pressed, final boolean on, final String what,
                                  final String source) {
        return denonClient.power(pressed.getT1(), on)
            .doOnSuccess(done -> log.info("{} {} by {} from the {}", pressed.getT1(), what, pressed.getT2(), source));
    }
}

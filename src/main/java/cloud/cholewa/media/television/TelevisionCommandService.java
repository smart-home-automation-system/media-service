package cloud.cholewa.media.television;

import cloud.cholewa.media.amplifier.HouseholdMembers;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.error.TelevisionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

//The commands to a television pressed by a member (HAS-537): on, off and the input. The television first - 404
//UNKNOWN_TELEVISION, and 409 TELEVISION_COMMAND_NOT_SUPPORTED for a command its vendor does not take (the input of the
//Samsung) - then the member, found as for the unlock of the amplifier (no role or permission judged, owner 2026-11-27),
//then the command, sent once and never retried. On the LG, on is the wake through amx-service (it answers nothing in
//standby, so there is no SSAP command to switch it on), confirmed by the next readings (WakeWatch); off and the input go
//over SSAP. The Samsung takes on and off over IP Control (HAS-578) - it answers in standby, so no wake. Every command is
//an INFO line with the member, the source and the outcome
@Slf4j
@Service
public class TelevisionCommandService {

    private static final Set<TelevisionVendor> POWERED = Set.of(TelevisionVendor.LG, TelevisionVendor.SAMSUNG);
    private static final Set<TelevisionVendor> SWITCHING_INPUT = Set.of(TelevisionVendor.LG);

    private final Map<Integer, Television> televisions;
    private final HouseholdMembers householdMembers;
    private final TelevisionClient televisionClient;
    private final SamsungTelevisionCommands samsungCommands;
    private final TelevisionWake televisionWake;
    private final WakeWatch wakeWatch;
    private final Clock clock;

    public TelevisionCommandService(
        final TelevisionProperties properties,
        final HouseholdMembers householdMembers,
        final TelevisionClient televisionClient,
        final SamsungTelevisionCommands samsungCommands,
        final TelevisionWake televisionWake,
        final WakeWatch wakeWatch,
        final Clock clock
    ) {
        this.televisions = properties.televisions().stream()
            .collect(Collectors.toUnmodifiableMap(Television::id, Function.identity()));
        this.householdMembers = householdMembers;
        this.televisionClient = televisionClient;
        this.samsungCommands = samsungCommands;
        this.televisionWake = televisionWake;
        this.wakeWatch = wakeWatch;
        this.clock = clock;
        checkOneWakeable(properties);
    }

    //the master wakes one television, by its MAC in the program of Television: a second LG would be woken by the wake of
    //the first - refused at the start
    private static void checkOneWakeable(final TelevisionProperties properties) {
        if (properties.televisions().stream().filter(television -> television.vendor() == TelevisionVendor.LG).count() > 1) {
            throw new IllegalStateException("The Television master wakes one television, but more than one lg is configured");
        }
    }

    public Mono<Void> power(final int id, final boolean on, final String source, final String member) {
        return command(id, POWERED, on ? "switched on" : "switched off", source, member,
            television -> powerOf(television, on));
    }

    public Mono<Void> input(final int id, final String input, final String source, final String member) {
        return command(id, SWITCHING_INPUT, "switched to " + input, source, member,
            television -> televisionClient.switchInput(television, input));
    }

    //the LG over the wake and SSAP, the Samsung over IP Control
    private Mono<Void> powerOf(final Television television, final boolean on) {
        return switch (television.vendor()) {
            case LG -> on ? switchOn(television) : televisionClient.turnOff(television);
            case SAMSUNG -> samsungCommands.power(television, on);
        };
    }

    private Mono<Void> command(
        final int id,
        final Set<TelevisionVendor> vendors,
        final String what,
        final String source,
        final String member,
        final Function<Television, Mono<Void>> command
    ) {
        return commandable(id, vendors)
            .zipWhen(television -> householdMembers.known(member))
            .flatMap(pressed -> carriedOut(pressed, what, source, command))
            .doOnError(failure -> log.info("The television {} was not {} for {} from the {}: {}", id, what, member, source,
                failure instanceof TelevisionException refused ? refused.getError().name() : failure.toString()));
    }

    private Mono<Television> commandable(final int id, final Set<TelevisionVendor> vendors) {
        return Mono.justOrEmpty(televisions.get(id))
            .switchIfEmpty(Mono.error(() -> new TelevisionException.UnknownTelevision(id)))
            .filter(television -> vendors.contains(television.vendor()))
            .switchIfEmpty(Mono.error(() -> new TelevisionException.CommandNotSupported(nameOf(televisions.get(id)))));
    }

    private static Mono<Void> carriedOut(
        final Tuple2<Television, String> pressed,
        final String what,
        final String source,
        final Function<Television, Mono<Void>> command
    ) {
        return command.apply(pressed.getT1())
            .doOnSuccess(done -> log.info("{} {} by {} from the {}", pressed.getT1(), what, pressed.getT2(), source));
    }

    //the wake is waited for by the next readings only once it went out
    private Mono<Void> switchOn(final Television television) {
        return televisionWake.wake()
            .then(Mono.fromRunnable(() -> wakeWatch.woken(television, clock.instant())));
    }

    //a television has no name of its own: its vendor and its room
    private static String nameOf(final Television television) {
        return television.vendor().name().toLowerCase(Locale.ROOT) + " " + television.room().getValue();
    }
}

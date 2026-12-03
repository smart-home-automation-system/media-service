package cloud.cholewa.media.treadmill;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.error.TelevisionException;
import cloud.cholewa.media.television.TelevisionClient;
import cloud.cholewa.media.television.TelevisionWake;
import cloud.cholewa.media.television.WakeWatch;
import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.RuleDecision.RuleAction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

//The television rule of the treadmill (HAS-538, owner 2026-11-28): the LG of media.treadmill.television follows the plug
//of the treadmill. Every 15 s a pass takes the latest reading of the plug (TreadmillPlug - never a read of its own) and
//the state of the rule from the database, decides (RuleDecision) and sends at most one command: the switch-on of the plug
//wakes the television through amx-service, the next passes send the input until the television takes it, and once the
//belt has not worked for off-after without a break - counted from the switch-on too - the television is switched off. A
//television already on is switched and switched off the same way (owner, 2026-12-03); one switched on by hand without
//the treadmill is never touched. A failed reading, or none yet, holds the rule where it is. A wake and an off are sent
//once - their state is stored before them - only the input is sent again by the next pass, and every command is an INFO
//line; a failed read or write of the state is a WARN at the first failure and an INFO when it works again
@Slf4j
@Component
public class TreadmillRule {

    //below the delay of 15 s; one command a pass - the wake waits up to 10 s for amx-service, an input or an off up to the
    //timeout of the television, which must be below it (checked at the start)
    static final Duration LIMIT = Duration.ofSeconds(12);

    private final TreadmillProperties properties;
    private final Television television;
    private final TreadmillPlug plug;
    private final TreadmillRuleRepository repository;
    private final TelevisionClient televisionClient;
    private final TelevisionWake televisionWake;
    private final WakeWatch wakeWatch;
    private final Clock clock;
    private final AtomicBoolean stateFailing = new AtomicBoolean();

    public TreadmillRule(final TreadmillProperties properties, final TelevisionProperties televisionProperties,
                         final TreadmillPlug plug, final TreadmillRuleRepository repository,
                         final TelevisionClient televisionClient, final TelevisionWake televisionWake,
                         final WakeWatch wakeWatch, final Clock clock) {
        this.properties = properties;
        this.television = television(properties, televisionProperties);
        this.plug = plug;
        this.repository = repository;
        this.televisionClient = televisionClient;
        this.televisionWake = televisionWake;
        this.wakeWatch = wakeWatch;
        this.clock = clock;
    }

    //refused at the start: the rule switches an LG of the list only (never the Samsung), and a command the pass would cut
    //every time would never be carried out
    private static Television television(final TreadmillProperties properties,
                                         final TelevisionProperties televisionProperties) {
        final Television television = televisionProperties.televisions().stream()
            .filter(candidate -> candidate.id() == properties.television())
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("media.treadmill.television " + properties.television()
                + " is not a television of media.televisions"));
        if (television.vendor() != TelevisionVendor.LG) {
            throw new IllegalStateException("The treadmill switches an lg television only, not " + television);
        }
        if (television.timeout().compareTo(LIMIT) >= 0) {
            throw new IllegalStateException("The timeout of " + television + " must be below " + LIMIT
                + ", the limit of the pass of the treadmill rule");
        }
        return television;
    }

    //the first pass a few seconds after the first reading of the plug
    @Scheduled(initialDelayString = "PT8S", fixedDelayString = "PT15S")
    Mono<Void> follow() {
        return ScheduledPass.bounded("treadmill rule", LIMIT, this::followOnce);
    }

    Mono<Void> followOnce() {
        return Mono.justOrEmpty(plug.latest())
            .ofType(Answered.class)
            .zipWhen(reading -> repository.state())
            .flatMap(this::judged)
            .doOnNext(saved -> stateWorks())
            .onErrorResume(failure -> Mono.fromRunnable(() -> stateFailed(failure)))
            .then();
    }

    //the input is the only command whose outcome decides the state, so it is stored after the command; every other state
    //is stored before its command: a wake or an off is never sent twice - not by a pass cut while it waits for the
    //command, nor by passes whose write fails
    private Mono<RuleState> judged(final Tuple2<Answered, RuleState> current) {
        final RuleDecision decision = RuleDecision.of(current.getT2(), current.getT1(), properties.offAfter());
        return decision.action() == RuleAction.INPUT
            ? input(decision).flatMap(next -> savedIfChanged(next, current.getT2()))
            : savedIfChanged(decision.next(), current.getT2()).flatMap(next -> sent(decision));
    }

    private Mono<RuleState> savedIfChanged(final RuleState next, final RuleState stored) {
        return Mono.just(next)
            .filter(changed -> !changed.equals(stored))
            .flatMap(repository::save)
            .thenReturn(next);
    }

    //the command once its state is stored: never an error - a failed command is logged
    private Mono<RuleState> sent(final RuleDecision decision) {
        return switch (decision.action()) {
            case WAKE -> wake(decision);
            case GIVE_UP_INPUT -> Mono.fromSupplier(() -> givenUp(decision));
            case OFF -> off(decision);
            case NONE, INPUT -> Mono.just(decision.next());
        };
    }

    private Mono<RuleState> wake(final RuleDecision decision) {
        return televisionWake.wake()
            .then(Mono.fromRunnable(this::woken))
            .thenReturn(decision.next())
            .onErrorResume(failure -> Mono.fromSupplier(() -> notWoken(decision, failure)));
    }

    private void woken() {
        wakeWatch.woken(television, clock.instant());
        log.info("The treadmill was switched on: {} woken, {} follows", television, properties.input());
    }

    //the input is sent again by the next pass - a failed wake too: the television may be on all the same
    private RuleState notWoken(final RuleDecision decision, final Throwable failure) {
        log.warn("The treadmill was switched on, but {} was not woken: {}", television, reason(failure));
        return decision.ifFailed();
    }

    private Mono<RuleState> input(final RuleDecision decision) {
        return televisionClient.switchInput(television, properties.input())
            .then(Mono.fromRunnable(() -> log.info("{} switched to {} for the treadmill", television, properties.input())))
            .thenReturn(decision.next())
            .onErrorResume(failure -> Mono.fromSupplier(() -> inputNotTaken(decision, failure)));
    }

    //a television still coming up takes no command yet; the next pass sends the input again
    private RuleState inputNotTaken(final RuleDecision decision, final Throwable failure) {
        log.info("{} did not take {} yet, the next pass sends it again: {}", television, properties.input(),
            reason(failure));
        return decision.ifFailed();
    }

    private RuleState givenUp(final RuleDecision decision) {
        log.warn("{} did not take {} within {} of the switch-on of the treadmill; it is switched off all the same",
            television, properties.input(), RuleDecision.INPUT_BOUND);
        return decision.next();
    }

    private Mono<RuleState> off(final RuleDecision decision) {
        return televisionClient.turnOff(television)
            .then(Mono.fromRunnable(() -> log.info("The belt of the treadmill has not worked for {}: {} switched off",
                properties.offAfter(), television)))
            .thenReturn(decision.next())
            .onErrorResume(failure -> Mono.fromSupplier(() -> notOff(decision, failure)));
    }

    //an LG not reached is in standby already - switched off by hand; anything else is not repeated: the next switch-on of
    //the plug starts the rule again
    private RuleState notOff(final RuleDecision decision, final Throwable failure) {
        if (failure instanceof TelevisionException.Unavailable) {
            log.info("The belt of the treadmill has not worked for {}: {} is off already", properties.offAfter(),
                television);
        } else {
            log.warn("The belt of the treadmill has not worked for {}, but {} was not switched off: {}",
                properties.offAfter(), television, reason(failure));
        }
        return decision.ifFailed();
    }

    //only the code of a refusal - never what the television or amx-service said
    private static String reason(final Throwable failure) {
        return failure instanceof TelevisionException refused ? refused.getError().name() : failure.toString();
    }

    private void stateWorks() {
        if (stateFailing.compareAndSet(true, false)) {
            log.info("The state of the treadmill rule is read and stored again");
        }
    }

    private void stateFailed(final Throwable failure) {
        if (stateFailing.compareAndSet(false, true)) {
            log.warn("The state of the treadmill rule could not be read or stored, the next pass tries again: {}",
                failure.toString());
        }
    }
}

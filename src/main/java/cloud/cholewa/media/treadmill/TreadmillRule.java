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
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.http.ShellyTimeouts;
import cloud.cholewa.shelly.model.SwitchStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

//The television rule of the treadmill (HAS-538, owner 2026-11-28): the LG of media.treadmill.television follows the plug
//of the treadmill. Every 15 s a pass takes the latest reading of the plug (TreadmillPlug - no read of its own but the
//one right before the plug is switched off, HAS-584) and the state of the rule from the database, decides
//(RuleDecision) and sends at most one command: the switch-on of the plug
//wakes the television through amx-service, the next passes send the input until the television takes it, and once the
//belt has not worked for off-after without a break - counted from the switch-on too - the television is switched off. A
//television already on is switched and switched off the same way (owner, 2026-12-03); one switched on by hand without
//the treadmill is never touched. A failed reading, or none yet, holds the rule where it is. A wake and an off are sent
//once - their state is stored before them - only the input is sent again by the next pass, and every command is an INFO
//line; a failed read or write of the state is a WARN at the first failure and an INFO when it works again.
//
//The plug after the television (HAS-584, owner 2026-12-04): the pass after an off that was carried out - or that found the
//television off already - switches the plug of the treadmill off; an off the television refused or did not answer leaves
//the plug on. Power is never taken from a working belt: the plug is switched off only when the latest reading shows the
//relay on and a draw below standby-power, no reading of the tracker saw the belt work within off-after, and a read of the
//rule's own right before the command shows the same. Any doubt - a failed read, a higher draw - leaves the plug on; the
//command is sent once, its state stored before it, and nothing is tried again. A plug that took the command is stored
//with its relay off, so that switching it on again right away is a switch-on like any other
@Slf4j
@Component
public class TreadmillRule {

    //below the delay of 15 s; one command a pass - the wake waits up to 10 s for amx-service, an input or an off up to the
    //timeout of the television, which must be below it (checked at the start)
    static final Duration LIMIT = Duration.ofSeconds(12);

    //the read of the plug before it is switched off is cut after this long, so the command after it still fits the pass:
    //the two together must be below the limit (checked at the start)
    static final Duration PLUG_READ_LIMIT = Duration.ofSeconds(4);

    private final TreadmillProperties properties;
    private final Television television;
    private final TreadmillPlug plug;
    private final TreadmillRuleRepository repository;
    private final TelevisionClient televisionClient;
    private final TelevisionWake televisionWake;
    private final WakeWatch wakeWatch;
    private final ShellyRpcClient shellyRpcClient;
    private final Duration plugCall;
    private final Clock clock;
    private final AtomicBoolean stateFailing = new AtomicBoolean();
    //when the rule last switched the plug off - in memory: after a start of the pod no reading from before it is left
    private final AtomicReference<LocalDateTime> plugSwitchedOffAt = new AtomicReference<>();

    public TreadmillRule(final TreadmillProperties properties, final TelevisionProperties televisionProperties,
                         final TreadmillPlug plug, final TreadmillRuleRepository repository,
                         final TelevisionClient televisionClient, final TelevisionWake televisionWake,
                         final WakeWatch wakeWatch, final ShellyRpcClient shellyRpcClient,
                         final ShellyTimeouts shellyTimeouts, final Clock clock) {
        refuseUnsafePlugSettings(properties, shellyTimeouts);
        this.properties = properties;
        this.television = television(properties, televisionProperties);
        this.plug = plug;
        this.repository = repository;
        this.televisionClient = televisionClient;
        this.televisionWake = televisionWake;
        this.wakeWatch = wakeWatch;
        this.shellyRpcClient = shellyRpcClient;
        this.plugCall = shellyTimeouts.call();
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

    //refused at the start: a standby draw that is not below the working one would call a working belt standing, and a
    //read and a command of the plug that do not fit one pass would be cut between the two
    private static void refuseUnsafePlugSettings(final TreadmillProperties properties,
                                                 final ShellyTimeouts shellyTimeouts) {
        if (properties.standbyPower() >= properties.workingPower()) {
            throw new IllegalStateException("media.treadmill.standby-power (" + properties.standbyPower()
                + ") must be below media.treadmill.working-power (" + properties.workingPower() + ")");
        }
        if (PLUG_READ_LIMIT.plus(shellyTimeouts.call()).compareTo(LIMIT) >= 0) {
            throw new IllegalStateException("The read of the plug of the treadmill (" + PLUG_READ_LIMIT
                + ") and a whole call of it (" + shellyTimeouts.call() + ") must together be below " + LIMIT
                + ", the limit of the pass of the treadmill rule");
        }
    }

    //the first pass a few seconds after the first reading of the plug
    @Scheduled(initialDelayString = "PT8S", fixedDelayString = "PT15S")
    Mono<Void> follow() {
        return ScheduledPass.bounded("treadmill rule", LIMIT, this::followOnce);
    }

    Mono<Void> followOnce() {
        return Mono.justOrEmpty(plug.latest())
            .ofType(Answered.class)
            .filter(this::takenAfterTheSwitchOff)
            .zipWhen(reading -> repository.state())
            .flatMap(this::judged)
            .doOnNext(saved -> stateWorks())
            .onErrorResume(failure -> Mono.fromRunnable(() -> stateFailed(failure)))
            .then();
    }

    //the rule switched the plug off and stored its relay as off: a reading that came within a whole call of the plug after
    //that may have been taken before it, and its relay on would be read as a switch-on. Such a reading holds the rule
    private boolean takenAfterTheSwitchOff(final Answered reading) {
        final LocalDateTime switchedOffAt = plugSwitchedOffAt.get();
        return switchedOffAt == null || reading.at().isAfter(switchedOffAt.plus(plugCall));
    }

    //the input is stored after the command, since its outcome decides the state; every other state is stored before its
    //command: a wake, an off of the television or of the plug is never sent twice - not by a pass cut while it waits for
    //the command, nor by passes whose write fails. The off of the television is stored as the end of the rule first, and
    //as "the plug is next" only once it was carried out; the relay of a plug that took its switch-off is stored as off
    //after the command
    private Mono<RuleState> judged(final Tuple2<Answered, RuleState> current) {
        final Answered reading = current.getT1();
        final RuleState stored = current.getT2();
        final RuleDecision decision =
            RuleDecision.of(stored, reading, properties.offAfter(), properties.standbyPower());
        return switch (decision.action()) {
            case INPUT -> input(decision).flatMap(next -> savedIfChanged(next, stored));
            case OFF -> savedIfChanged(decision.ifFailed(), stored)
                .flatMap(ended -> off(decision))
                .flatMap(after -> savedIfChanged(after, decision.ifFailed()));
            default -> savedIfChanged(decision.next(), stored)
                .flatMap(next -> sent(decision, reading))
                .flatMap(after -> savedIfChanged(after, decision.next()));
        };
    }

    private Mono<RuleState> savedIfChanged(final RuleState next, final RuleState stored) {
        return Mono.just(next)
            .filter(changed -> !changed.equals(stored))
            .flatMap(repository::save)
            .thenReturn(next);
    }

    //the command once its state is stored: never an error - a failed command is logged
    private Mono<RuleState> sent(final RuleDecision decision, final Answered reading) {
        return switch (decision.action()) {
            case WAKE -> wake(decision);
            case GIVE_UP_INPUT -> Mono.fromSupplier(() -> givenUp(decision));
            case PLUG_OFF -> plugOff(decision, reading);
            case KEEP_PLUG_ON -> Mono.fromSupplier(() -> plugKeptOn(decision, reading));
            case NONE, INPUT, OFF -> Mono.just(decision.next());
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
            .then(Mono.fromRunnable(() -> log.info(
                "The belt of the treadmill has not worked for {}: {} switched off, the plug of the treadmill is next",
                properties.offAfter(), television)))
            .thenReturn(decision.next())
            .onErrorResume(failure -> Mono.fromSupplier(() -> notOff(decision, failure)));
    }

    //an LG not reached is in standby already - switched off by hand - and the plug is next all the same; anything else is
    //not repeated and leaves the plug on (owner, 2026-12-04): the next switch-on of the plug starts the rule again
    private RuleState notOff(final RuleDecision decision, final Throwable failure) {
        if (failure instanceof TelevisionException.Unavailable) {
            log.info("The belt of the treadmill has not worked for {}: {} is off already, the plug of the treadmill is next",
                properties.offAfter(), television);
            return decision.next();
        }
        log.warn("The belt of the treadmill has not worked for {}, but {} was not switched off - the plug of the treadmill"
            + " is left on: {}", properties.offAfter(), television, reason(failure));
        return decision.ifFailed();
    }

    //the plug after its television. The latest reading showed the belt certainly standing (RuleDecision); the command
    //still waits for the readings of the tracker and for one more read of the plug - any doubt leaves the plug on. A
    //plug that took the command has its relay off: stored so, the next switch-on is one - also one that comes before a
    //pass met a reading with the relay off
    private Mono<RuleState> plugOff(final RuleDecision decision, final Answered reading) {
        return Mono.just(reading)
            .filter(this::restedForOffAfter)
            .flatMap(rested -> standingNow())
            .flatMap(standing -> switchedOff())
            .map(switchedOffAt -> decision.next().withLastOutput(false))
            .defaultIfEmpty(decision.next());
    }

    //every reading of the tracker counts, not only the ones a pass of the rule met: one that saw the belt work within
    //off-after leaves the plug on. Nothing seen since the start of the pod leaves the stored last sight to decide
    private boolean restedForOffAfter(final Answered reading) {
        final boolean rested = plug.lastWorkingAt()
            .map(lastWorkingAt -> !lastWorkingAt.plus(properties.offAfter()).isAfter(reading.at()))
            .orElse(true);
        if (!rested) {
            log.info("The belt of the treadmill worked within the last {}: its plug is left on", properties.offAfter());
        }
        return rested;
    }

    //a read of the rule's own right before the command, cut early enough for the command to fit the pass: empty - the
    //plug is left on - when the plug does not answer in time or the belt does not certainly stand
    private Mono<SwitchStatus> standingNow() {
        return shellyRpcClient.switchStatus(properties.address(), TreadmillTracker.SWITCH_ID)
            .timeout(PLUG_READ_LIMIT)
            .onErrorResume(failure -> Mono.fromRunnable(() -> plugNotRead(failure)))
            .filter(this::standing);
    }

    private void plugNotRead(final Throwable failure) {
        log.warn("The plug of the treadmill could not be read before it is switched off, so it is left on: {}",
            failure.toString());
    }

    private boolean standing(final SwitchStatus status) {
        final boolean standing = RuleDecision.standing(Boolean.TRUE.equals(status.getOutput()), status.getApower(),
            properties.standbyPower());
        if (!standing) {
            log.info("Nothing is sent to the plug of the treadmill: read before the command, its relay is {} and it draws"
                    + " {} W - the belt certainly stands only with the relay on and below {} W", status.getOutput(),
                status.getApower(), properties.standbyPower());
        }
        return standing;
    }

    //sent once, never an error: when the plug took the command, or empty - a plug that did not take it is left as it is
    private Mono<LocalDateTime> switchedOff() {
        return shellyRpcClient.switchSet(properties.address(), TreadmillTracker.SWITCH_ID, false)
            .then(Mono.fromSupplier(this::plugSwitchedOff))
            .onErrorResume(failure -> Mono.fromRunnable(() -> plugNotSwitchedOff(failure)));
    }

    private LocalDateTime plugSwitchedOff() {
        final LocalDateTime now = LocalDateTime.now(clock);
        plugSwitchedOffAt.set(now);
        log.info("{} is off and the belt of the treadmill stands: the plug of the treadmill switched off", television);
        return now;
    }

    private void plugNotSwitchedOff(final Throwable failure) {
        log.warn("The plug of the treadmill was not switched off after {}, it is left as it is: {}", television,
            failure.toString());
    }

    private RuleState plugKeptOn(final RuleDecision decision, final Answered reading) {
        log.info("{} is off, but the plug of the treadmill draws {} W - the belt certainly stands only below {} W: the"
            + " plug is left on", television, reading.power(), properties.standbyPower());
        return decision.next();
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

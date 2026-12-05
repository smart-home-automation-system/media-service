package cloud.cholewa.media.treadmill;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.treadmill.PlugReading.Answered;
import cloud.cholewa.media.treadmill.PlugReading.Failed;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.http.ShellyTimeouts;
import cloud.cholewa.shelly.model.EnergyCounter;
import cloud.cholewa.shelly.model.SwitchStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

//The treadmill (HAS-540): its Shelly plug read every 10 s (Switch.GetStatus of the switch 0). Every reading, answered or
//failed, is the latest of TreadmillPlug; one that answered is a step of the sessions (TreadmillSessions). A failed
//reading - no answer, or a status without the draw or the energy counter - is not known and changes nothing. The
//database is the state of the sessions: a restart within the pause continues the open one. A failed reading is a WARN
//once media.treadmill.failures-before-warn readings in a row failed (HAS-582 - a single one that fails is DEBUG) and an
//INFO when the plug answers again after that WARN only; a failed write is a WARN at the first failure and an INFO when
//the writes work again; never one a pass
@Slf4j
@Component
public class TreadmillTracker {

    //below the delay of 10 s; a whole call of the plug (connect and response, shelly.client.*) must be below it
    static final Duration LIMIT = Duration.ofSeconds(8);

    //the one switch of the plug - read here, switched off by the television rule (HAS-584)
    static final int SWITCH_ID = 0;

    private final TreadmillProperties properties;
    private final ShellyRpcClient shellyRpcClient;
    private final TreadmillSessionRepository repository;
    private final TreadmillPlug plug;
    private final Clock clock;
    private final AtomicInteger failedReadings = new AtomicInteger();
    private final AtomicBoolean storeFailing = new AtomicBoolean();

    public TreadmillTracker(final TreadmillProperties properties, final ShellyRpcClient shellyRpcClient,
                            final ShellyTimeouts shellyTimeouts, final TreadmillSessionRepository repository,
                            final TreadmillPlug plug, final Clock clock) {
        //refused at the start: a call the pass would cut every time would never be read
        if (shellyTimeouts.call().compareTo(LIMIT) >= 0) {
            throw new IllegalStateException("A whole call of the plug of the treadmill (" + shellyTimeouts.call()
                + ") must be below " + LIMIT + ", the limit of the pass of the tracker");
        }
        this.properties = properties;
        this.shellyRpcClient = shellyRpcClient;
        this.repository = repository;
        this.plug = plug;
        this.clock = clock;
    }

    //the first pass a few seconds after the start
    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "PT10S")
    Mono<Void> track() {
        return ScheduledPass.bounded("treadmill", LIMIT, this::trackOnce);
    }

    Mono<Void> trackOnce() {
        return read()
            .doOnNext(plug::update)
            .ofType(Answered.class)
            .flatMap(this::store);
    }

    //never an error: a reading that did not answer is a Failed one; "now" is read when the answer came
    private Mono<PlugReading> read() {
        return shellyRpcClient.switchStatus(properties.address(), SWITCH_ID)
            .map(this::answered)
            .doOnNext(reading -> readWorks())
            .onErrorResume(failure -> Mono.fromSupplier(() -> failed(failure)));
    }

    private PlugReading answered(final SwitchStatus status) {
        final Double power = status.getApower();
        final Double energyTotal = energyTotal(status.getAenergy());
        if (power == null || energyTotal == null) {
            throw new IncompleteStatus();
        }
        final boolean output = Boolean.TRUE.equals(status.getOutput());
        return new Answered(LocalDateTime.now(clock), output, power, energyTotal,
            output && power >= properties.workingPower());
    }

    private static Double energyTotal(final EnergyCounter energy) {
        return energy == null ? null : energy.getTotal();
    }

    //the return is told only when the failures were warned of
    private void readWorks() {
        if (failedReadings.getAndSet(0) >= properties.failuresBeforeWarn()) {
            log.info("The plug of the treadmill answers again");
        }
    }

    //a WARN once, when the failures in a row reach the threshold; below it DEBUG, above it nothing
    private PlugReading failed(final Throwable failure) {
        final int failures = failedReadings.incrementAndGet();
        if (failures == properties.failuresBeforeWarn()) {
            log.warn("The plug of the treadmill could not be read {} times in a row, the next pass tries again: {}",
                failures, failure.toString());
        } else if (failures < properties.failuresBeforeWarn()) {
            log.debug("The plug of the treadmill could not be read ({} in a row), the next pass tries again: {}",
                failures, failure.toString());
        }
        return new Failed(LocalDateTime.now(clock));
    }

    private Mono<Void> store(final Answered reading) {
        return writesOf(reading)
            .flatMapMany(Flux::fromIterable)
            .concatMap(this::written)
            .then(Mono.<Void>fromRunnable(this::stored))
            .onErrorResume(failure -> Mono.fromRunnable(() -> notStored(failure)));
    }

    private Mono<List<TreadmillSessionWrite>> writesOf(final Answered reading) {
        return repository.openSession()
            .map(open -> TreadmillSessions.withSession(open, reading, properties.pause()))
            .switchIfEmpty(Mono.fromSupplier(() -> TreadmillSessions.withoutSession(reading)));
    }

    private Mono<Void> written(final TreadmillSessionWrite write) {
        return repository.write(write).then(Mono.fromRunnable(() -> logged(write)));
    }

    private static void logged(final TreadmillSessionWrite write) {
        if (write instanceof Start start) {
            log.info("The belt of the treadmill works, its session started at {}", start.at());
        } else if (write instanceof End(long sessionId, LocalDateTime at)) {
            log.info("Treadmill session {} ended at {}", sessionId, at);
        }
    }

    private void stored() {
        if (storeFailing.compareAndSet(true, false)) {
            log.info("The readings of the treadmill are stored again");
        }
    }

    private void notStored(final Throwable failure) {
        if (storeFailing.compareAndSet(false, true)) {
            log.warn("The reading of the treadmill could not be stored, the next pass tries again: {}",
                failure.toString());
        }
    }

    //a status of the plug without its draw or its energy counter: the sessions cannot be judged from it
    static final class IncompleteStatus extends RuntimeException {
        IncompleteStatus() {
            super("The status of the plug has no apower or no aenergy.total");
        }
    }
}

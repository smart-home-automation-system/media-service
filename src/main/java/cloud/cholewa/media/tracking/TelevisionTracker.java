package cloud.cholewa.media.tracking;

import cloud.cholewa.commons.scheduling.ScheduledPass;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.television.TelevisionReader;
import cloud.cholewa.media.television.TelevisionReading;
import cloud.cholewa.media.television.TelevisionReading.TelevisionState;
import cloud.cholewa.media.television.WakeWatch;
import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Start;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

//The state of the televisions (HAS-534): every television of media.televisions[] read every 30 s through the reader of
//its vendor, all at once and each on its own - a television that hangs until its timeout never holds the other. A reading
//that answered is the current row of television_state and a step of its sessions (TelevisionSessions); a FAILED reading
//is not known and changes nothing - not even last_checked_at. The database is the state: nothing of it is kept in memory,
//so a restart within the gap of 5 minutes continues the open session (only the input of the latest reading is, for GET
//televisions - TelevisionInputs, HAS-535). A failed write is a WARN at the first failure of a television and an INFO when
//its writes work again, never one a pass
@Slf4j
@Component
public class TelevisionTracker {

    //below the delay of 30 s: the readings run at once, each bounded by its timeout (PT5S today) - which must be below
    //this limit, or an LG in standby, read off only once its timeout ran out, would be cut every pass and never stored
    static final Duration LIMIT = Duration.ofSeconds(25);

    private final TelevisionProperties properties;
    private final Map<TelevisionVendor, TelevisionReader> readers;
    private final TelevisionStateRepository repository;
    private final WakeWatch wakeWatch;
    private final TelevisionInputs inputs;
    private final Clock clock;
    //the televisions whose last reading could not be stored
    private final Set<Integer> storeFailing = ConcurrentHashMap.newKeySet();

    public TelevisionTracker(final TelevisionProperties properties, final List<TelevisionReader> readers,
                             final TelevisionStateRepository repository, final WakeWatch wakeWatch,
                             final TelevisionInputs inputs, final Clock clock) {
        this.properties = properties;
        this.readers = readers.stream()
            .collect(Collectors.toUnmodifiableMap(TelevisionReader::vendor, Function.identity(), (one, another) -> {
                throw new IllegalStateException("Two readers of " + one.vendor() + ": " + one.getClass().getSimpleName()
                    + " and " + another.getClass().getSimpleName());
            }));
        this.repository = repository;
        this.wakeWatch = wakeWatch;
        this.inputs = inputs;
        this.clock = clock;
        properties.televisions().forEach(this::checkTrackable);
    }

    //refused at the start, not at the first pass
    private void checkTrackable(final Television television) {
        if (!readers.containsKey(television.vendor())) {
            throw new IllegalStateException("No reader for " + television);
        }
        if (television.timeout().compareTo(LIMIT) >= 0) {
            throw new IllegalStateException("The timeout of " + television + " must be below " + LIMIT
                + ", the limit of the pass of the tracker");
        }
    }

    //the first pass a few seconds after the start
    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT30S")
    Mono<Void> track() {
        return ScheduledPass.bounded("television state", LIMIT, this::trackAll);
    }

    Mono<Void> trackAll() {
        return Flux.fromIterable(properties.televisions())
            .flatMap(this::track)
            .then();
    }

    //every reading, FAILED included, tells the watch of a wake on its way (HAS-537) and the inputs answered by GET
    //televisions (HAS-535)
    private Mono<Void> track(final Television television) {
        return readers.get(television.vendor()).read(television)
            .doOnNext(reading -> read(television, reading))
            .filter(reading -> reading.state() != TelevisionState.FAILED)
            .flatMap(reading -> store(television, reading))
            .onErrorResume(failure -> Mono.fromRunnable(() -> notStored(television, failure)));
    }

    private void read(final Television television, final TelevisionReading reading) {
        wakeWatch.read(television, reading, clock.instant());
        inputs.read(television, reading);
    }

    //"now" is read when the reading came, inside the chain - never while the pass is built
    private Mono<Void> store(final Television television, final TelevisionReading reading) {
        final LocalDateTime at = LocalDateTime.now(clock);
        final boolean powered = reading.state() == TelevisionState.ON;
        return repository.recordState(television.id(), powered, at)
            .then(writesOf(television, powered, at))
            .flatMapMany(Flux::fromIterable)
            .concatMap(write -> written(television, write))
            .then(Mono.fromRunnable(() -> stored(television)));
    }

    private Mono<List<SessionWrite>> writesOf(final Television television, final boolean powered,
                                              final LocalDateTime at) {
        return repository.openSession(television.id())
            .map(open -> TelevisionSessions.withSession(television.id(), open, powered, at))
            .switchIfEmpty(Mono.fromSupplier(() -> TelevisionSessions.withoutSession(television.id(), powered, at)));
    }

    private Mono<Void> written(final Television television, final SessionWrite write) {
        return repository.write(write).then(Mono.fromRunnable(() -> logged(television, write)));
    }

    private static void logged(final Television television, final SessionWrite write) {
        if (write instanceof Start(int televisionId, LocalDateTime at)) {
            log.info("{} is on, its session started at {}", television, at);
        } else if (write instanceof End(long sessionId, LocalDateTime at)) {
            log.info("{} session {} ended at {}", television, sessionId, at);
        }
    }

    private void stored(final Television television) {
        if (storeFailing.remove(television.id())) {
            log.info("The readings of {} are stored again", television);
        }
    }

    private void notStored(final Television television, final Throwable failure) {
        if (storeFailing.add(television.id())) {
            log.warn("The reading of {} could not be stored, the next pass tries again: {}", television,
                failure.toString());
        }
    }
}

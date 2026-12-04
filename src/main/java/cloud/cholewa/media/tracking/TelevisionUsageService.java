package cloud.cholewa.media.tracking;

import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.error.TelevisionException;
import cloud.cholewa.media.usage.UsagePeriod;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The usage reads of the televisions (HAS-535): the state of every television of {@code media.televisions[]} with its
 * time today, and the sessions and the days of one television over a period. A television is found by its id in the list
 * - 404 {@code UNKNOWN_TELEVISION} - before its period is judged - 400 {@code INVALID_PERIOD}. The statements run one
 * after the other: the pool of 2 is shared with the trackers and the rule. "Now" is read when a read is subscribed.
 */
@Service
public class TelevisionUsageService {

    private final List<Television> televisions;
    private final Map<Integer, Television> byId;
    private final TelevisionUsageRepository repository;
    private final TelevisionInputs inputs;
    private final Clock clock;

    public TelevisionUsageService(final TelevisionProperties properties, final TelevisionUsageRepository repository,
                                  final TelevisionInputs inputs, final Clock clock) {
        this.televisions = List.copyOf(properties.televisions());
        this.byId = televisions.stream().collect(Collectors.toUnmodifiableMap(Television::id, Function.identity()));
        this.repository = repository;
        this.inputs = inputs;
        this.clock = clock;
    }

    //every television of the list, in its order
    public Flux<TelevisionResponse> televisions() {
        return Flux.fromIterable(televisions)
            .concatMap(this::television);
    }

    //the sessions with time in the period, from and to included, at most 92 days
    public Flux<TelevisionSessionResponse> sessions(final int id, final LocalDate from, final LocalDate to) {
        return known(id)
            .then(period(from, to))
            .flatMapMany(period -> sessionsOf(id, period));
    }

    //every day of the period, from and to included, at most 92 days
    public Flux<TelevisionDayResponse> days(final int id, final LocalDate from, final LocalDate to) {
        return known(id)
            .then(period(from, to))
            .flatMapMany(period -> repository.days(id, period.start(), period.end(), clock.getZone()));
    }

    //404 UNKNOWN_TELEVISION for an id that is not in the list
    private Mono<Void> known(final int id) {
        return Mono.justOrEmpty(byId.get(id))
            .switchIfEmpty(Mono.error(() -> new TelevisionException.UnknownTelevision(id)))
            .then();
    }

    private static Mono<UsagePeriod> period(final LocalDate from, final LocalDate to) {
        return Mono.fromCallable(() -> new UsagePeriod(from, to));
    }

    private Mono<TelevisionResponse> television(final Television television) {
        final LocalDateTime now = LocalDateTime.now(clock);
        final UsagePeriod today = UsagePeriod.day(now.toLocalDate());
        return repository.days(television.id(), today.start(), today.end(), clock.getZone())
            .map(TelevisionDayResponse::seconds)
            .reduce(0L, Long::sum)
            .zipWhen(todaySeconds -> state(television))
            .map(read -> responseOf(television, read, now));
    }

    //the stored state; not known before the first reading that answered
    private Mono<Optional<StoredState>> state(final Television television) {
        return repository.state(television.id())
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
    }

    private TelevisionResponse responseOf(final Television television, final Tuple2<Long, Optional<StoredState>> read,
                                          final LocalDateTime now) {
        return TelevisionResponse.of(television, read.getT2().orElse(null), inputs.input(television.id()).orElse(null),
            read.getT1(), now, TelevisionSessions.GAP);
    }

    private Flux<TelevisionSessionResponse> sessionsOf(final int id, final UsagePeriod period) {
        final LocalDateTime now = LocalDateTime.now(clock);
        return repository.sessions(id, period.start(), period.end(), clock.getZone())
            .map(session -> sessionOf(session, now));
    }

    //an open session is answered without an end while it lasts; one not seen for longer than the gap is not known to go
    //on, so it ended at its last sight - as the tracker will end it at the next reading that answers
    private static TelevisionSessionResponse sessionOf(final StoredSession session, final LocalDateTime now) {
        return new TelevisionSessionResponse(session.id(), session.startedAt(), endedAt(session, now), session.seconds());
    }

    private static LocalDateTime endedAt(final StoredSession session, final LocalDateTime now) {
        if (session.endedAt() != null) {
            return session.endedAt();
        }
        return session.lastSeenAt().plus(TelevisionSessions.GAP).isBefore(now) ? session.lastSeenAt() : null;
    }
}

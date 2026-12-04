package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.media.error.TreadmillException;
import cloud.cholewa.media.usage.UsagePeriod;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * The reads of the treadmill (HAS-540): its status from the latest reading of the plug and the stored sessions, the
 * sessions and the days of a period; the television rule and its switch (HAS-538). The statements run one after the
 * other - the pool of 2 is shared with the tracker and the rule.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TreadmillService {

    private final TreadmillProperties properties;
    private final TreadmillSessionRepository repository;
    private final TreadmillRuleRepository ruleRepository;
    private final TreadmillPlug plug;
    private final Clock clock;

    public Mono<TreadmillStatusResponse> status() {
        return Mono.defer(() -> statusAt(LocalDateTime.now(clock)));
    }

    //switched off, a rule in progress ends and the television is left as it is; 400 INVALID_AUTOMATION without enabled
    public Mono<TreadmillRuleResponse> automation(final TreadmillAutomationRequest request) {
        return Mono.justOrEmpty(request)
            .mapNotNull(TreadmillAutomationRequest::enabled)
            .switchIfEmpty(Mono.error(() -> new TreadmillException.InvalidAutomation("enabled is required")))
            .flatMap(ruleRepository::switchAutomation)
            .switchIfEmpty(Mono.error(() -> new IllegalStateException("The row of the treadmill rule is missing")))
            .doOnNext(state -> log.info("The switch of the television rule of the treadmill set to {}", state.automation()))
            .map(this::ruleOf);
    }

    //from and to included, at most 92 days - 400 INVALID_PERIOD otherwise
    public Flux<TreadmillSessionResponse> sessions(final LocalDate from, final LocalDate to) {
        return Mono.fromCallable(() -> new UsagePeriod(from, to))
            .flatMapMany(this::sessionsOf);
    }

    //every day from from to to, at most 92 days - 400 INVALID_PERIOD otherwise
    public Flux<TreadmillDayResponse> days(final LocalDate from, final LocalDate to) {
        return Mono.fromCallable(() -> new UsagePeriod(from, to))
            .flatMapMany(this::daysOf);
    }

    private Mono<TreadmillStatusResponse> statusAt(final LocalDateTime now) {
        final UsagePeriod today = UsagePeriod.day(now.toLocalDate());
        return repository.sessions(today.start(), today.end())
            .collectList()
            .map(TreadmillUsage::totalSeconds)
            .zipWhen(todaySeconds -> sessionStart(now))
            .zipWhen(use -> rule())
            .map(this::statusOf);
    }

    private TreadmillStatusResponse statusOf(
        final Tuple2<Tuple2<Long, Optional<LocalDateTime>>, Optional<TreadmillRuleResponse>> status) {
        return TreadmillStatusResponse.of(plug.latest().orElse(null), status.getT1().getT2().orElse(null),
            status.getT1().getT1(), status.getT2().orElse(null));
    }

    //the rule and its switch; not known only if its row is missing
    private Mono<Optional<TreadmillRuleResponse>> rule() {
        return ruleRepository.state()
            .map(this::ruleOf)
            .map(Optional::of)
            .defaultIfEmpty(Optional.empty());
    }

    private TreadmillRuleResponse ruleOf(final RuleState state) {
        return TreadmillRuleResponse.of(state, properties.offAfter());
    }

    //the start of the session in progress, if one lasts
    private Mono<Optional<LocalDateTime>> sessionStart(final LocalDateTime now) {
        return repository.openSession()
            .filter(open -> TreadmillUsage.lasts(open.lastSeenAt(), now, properties.pause()))
            .map(open -> Optional.of(open.startedAt()))
            .defaultIfEmpty(Optional.empty());
    }

    //"now" is read when the read is subscribed
    private Flux<TreadmillSessionResponse> sessionsOf(final UsagePeriod period) {
        final LocalDateTime now = LocalDateTime.now(clock);
        return repository.sessions(period.start(), period.end())
            .map(session -> TreadmillUsage.session(session, now, properties.pause()));
    }

    private Flux<TreadmillDayResponse> daysOf(final UsagePeriod period) {
        return repository.sessions(period.start(), period.end())
            .collectList()
            .flatMapIterable(sessions -> TreadmillUsage.days(period, sessions));
    }
}

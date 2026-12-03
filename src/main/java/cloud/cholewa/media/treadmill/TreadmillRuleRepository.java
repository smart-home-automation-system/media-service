package cloud.cholewa.media.treadmill;

import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

/**
 * The state of the television rule of the treadmill and its switch (HAS-538, V3) - one row, written by the pass of the rule
 * and by the switch of the API. The pass never writes the switch, and its phase is kept only while the switch is on: a rule
 * switched off between the read of a pass and its write stays ended. {@code TreadmillRuleRepositoryTest} runs them against
 * a PostgreSQL in Docker.
 */
@Repository
@RequiredArgsConstructor
public class TreadmillRuleRepository {

    private static final String COLUMNS = "automation, last_output, phase, started_at, last_working_at";

    private static final String STATE = "SELECT " + COLUMNS + " FROM treadmill_rule WHERE id = 1";

    //the phase and its times only while the switch is on - the CHECKs of V3 keep the times with the phase
    private static final String SAVE = """
        UPDATE treadmill_rule
        SET last_output     = :lastOutput,
            phase           = CASE WHEN automation THEN :phase ELSE 'idle' END,
            started_at      = CASE WHEN automation THEN :startedAt END,
            last_working_at = CASE WHEN automation THEN :lastWorkingAt END
        WHERE id = 1
        """;

    //switched off, a rule in progress ends: the television is left as it is
    private static final String AUTOMATION = """
        UPDATE treadmill_rule
        SET automation      = :automation,
            phase           = CASE WHEN :automation THEN phase ELSE 'idle' END,
            started_at      = CASE WHEN :automation THEN started_at END,
            last_working_at = CASE WHEN :automation THEN last_working_at END
        WHERE id = 1
        RETURNING\s""" + COLUMNS;

    private static final String LAST_OUTPUT = "lastOutput";
    private static final String STARTED_AT = "startedAt";
    private static final String LAST_WORKING_AT = "lastWorkingAt";

    private final DatabaseClient databaseClient;

    //the row inserted by V3; empty only if it was deleted
    public Mono<RuleState> state() {
        return databaseClient.sql(STATE)
            .map(TreadmillRuleRepository::state)
            .one();
    }

    public Mono<Void> save(final RuleState state) {
        DatabaseClient.GenericExecuteSpec spec = databaseClient.sql(SAVE)
            .bind("phase", state.phase().stored());
        spec = state.lastOutput() == null ? spec.bindNull(LAST_OUTPUT, Boolean.class) : spec.bind(LAST_OUTPUT, state.lastOutput());
        spec = bindTime(spec, STARTED_AT, state.startedAt());
        spec = bindTime(spec, LAST_WORKING_AT, state.lastWorkingAt());
        return spec.fetch().rowsUpdated().then();
    }

    public Mono<RuleState> switchAutomation(final boolean automation) {
        return databaseClient.sql(AUTOMATION)
            .bind("automation", automation)
            .map(TreadmillRuleRepository::state)
            .one();
    }

    private static DatabaseClient.GenericExecuteSpec bindTime(final DatabaseClient.GenericExecuteSpec spec,
                                                              final String name, final LocalDateTime time) {
        return time == null ? spec.bindNull(name, LocalDateTime.class) : spec.bind(name, time);
    }

    private static RuleState state(final Readable row) {
        return new RuleState(
            Boolean.TRUE.equals(row.get("automation", Boolean.class)),
            row.get("last_output", Boolean.class),
            RulePhase.ofStored(row.get("phase", String.class)),
            row.get("started_at", LocalDateTime.class),
            row.get("last_working_at", LocalDateTime.class));
    }
}

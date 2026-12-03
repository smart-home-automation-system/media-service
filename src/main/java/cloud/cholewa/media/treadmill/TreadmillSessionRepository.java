package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Seen;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

//The sessions of the treadmill (HAS-540, V2). A statement each, so a reading or a read holds a connection of the pool of
//2 for one round trip at a time; TreadmillSessionRepositoryTest runs them against a PostgreSQL in Docker
@Repository
@RequiredArgsConstructor
public class TreadmillSessionRepository {

    private static final String OPEN_SESSION = """
        SELECT id, started_at, last_seen_at, last_energy_total
        FROM treadmill_session
        WHERE ended_at IS NULL
        """;

    private static final String START_SESSION = """
        INSERT INTO treadmill_session (started_at, last_seen_at, energy_wh, last_energy_total)
        VALUES (:at, :at, 0, :energyTotal)
        """;

    //an ended session is never moved again
    private static final String SEEN = """
        UPDATE treadmill_session
        SET last_seen_at = :at, energy_wh = energy_wh + :energyAdded, last_energy_total = :energyTotal
        WHERE id = :sessionId AND ended_at IS NULL
        """;

    private static final String END_SESSION = """
        UPDATE treadmill_session SET ended_at = :at
        WHERE id = :sessionId AND ended_at IS NULL
        """;

    //the sessions that started within a period, the open one included
    private static final String SESSIONS = """
        SELECT id, started_at, last_seen_at, ended_at, energy_wh
        FROM treadmill_session
        WHERE started_at >= :from AND started_at < :to
        ORDER BY started_at
        """;

    private static final String SESSION_ID = "sessionId";
    private static final String AT = "at";
    private static final String ENERGY_TOTAL = "energyTotal";

    private final DatabaseClient databaseClient;

    //the session that has not ended, if any - at most one (the partial unique index of V2)
    public Mono<OpenTreadmillSession> openSession() {
        return databaseClient.sql(OPEN_SESSION)
            .map(row -> new OpenTreadmillSession(
                row.get("id", Long.class),
                row.get("started_at", LocalDateTime.class),
                row.get("last_seen_at", LocalDateTime.class),
                row.get("last_energy_total", Double.class)))
            .one();
    }

    //the sessions that started at or after from and before to, the earliest first
    public Flux<TreadmillSession> sessions(final LocalDateTime from, final LocalDateTime to) {
        return databaseClient.sql(SESSIONS)
            .bind("from", from)
            .bind("to", to)
            .map(TreadmillSessionRepository::session)
            .all();
    }

    public Mono<Void> write(final TreadmillSessionWrite write) {
        return switch (write) {
            case Start start -> start(start);
            case Seen seen -> seen(seen);
            case End end -> end(end);
        };
    }

    private Mono<Void> start(final Start start) {
        return databaseClient.sql(START_SESSION)
            .bind(AT, start.at())
            .bind(ENERGY_TOTAL, start.energyTotal())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> seen(final Seen seen) {
        return databaseClient.sql(SEEN)
            .bind(SESSION_ID, seen.sessionId())
            .bind(AT, seen.at())
            .bind("energyAdded", seen.energyAdded())
            .bind(ENERGY_TOTAL, seen.energyTotal())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> end(final End end) {
        return databaseClient.sql(END_SESSION)
            .bind(SESSION_ID, end.sessionId())
            .bind(AT, end.at())
            .fetch().rowsUpdated().then();
    }

    private static TreadmillSession session(final Readable row) {
        return new TreadmillSession(
            row.get("id", Long.class),
            row.get("started_at", LocalDateTime.class),
            row.get("last_seen_at", LocalDateTime.class),
            row.get("ended_at", LocalDateTime.class),
            row.get("energy_wh", Double.class));
    }
}

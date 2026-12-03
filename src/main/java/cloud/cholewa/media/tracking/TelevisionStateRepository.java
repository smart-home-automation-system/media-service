package cloud.cholewa.media.tracking;

import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Seen;
import cloud.cholewa.media.tracking.SessionWrite.Start;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.LocalDateTime;

//The tables of the state of the televisions (HAS-534, V1). PostgreSQL only - TelevisionStateRepositoryTest runs them
//against a PostgreSQL in Docker. A statement each, so a reading holds a connection of the pool of 2 for one round trip at
//a time
@Repository
@RequiredArgsConstructor
public class TelevisionStateRepository {

    //The current row of a television: powered and changed_at move only when the state changed, last_checked_at with every
    //reading - the comparison is with the table, so it holds across a restart
    private static final String RECORD_STATE = """
        INSERT INTO television_state (television_id, powered, changed_at, last_checked_at)
        VALUES (:televisionId, :powered, :at, :at)
        ON CONFLICT (television_id) DO UPDATE SET
            powered = EXCLUDED.powered,
            changed_at = CASE
                WHEN television_state.powered IS DISTINCT FROM EXCLUDED.powered THEN EXCLUDED.changed_at
                ELSE television_state.changed_at
            END,
            last_checked_at = EXCLUDED.last_checked_at
        """;

    private static final String OPEN_SESSION = """
        SELECT id, last_seen_at
        FROM television_session
        WHERE television_id = :televisionId AND ended_at IS NULL
        """;

    private static final String START_SESSION = """
        INSERT INTO television_session (television_id, started_at, last_seen_at)
        VALUES (:televisionId, :at, :at)
        """;

    //an ended session is never moved again
    private static final String SEEN = """
        UPDATE television_session SET last_seen_at = :at
        WHERE id = :sessionId AND ended_at IS NULL
        """;

    private static final String END_SESSION = """
        UPDATE television_session SET ended_at = :at
        WHERE id = :sessionId AND ended_at IS NULL
        """;

    private static final String TELEVISION_ID = "televisionId";
    private static final String SESSION_ID = "sessionId";
    private static final String AT = "at";

    private final DatabaseClient databaseClient;

    //whether a television was on at a time
    public Mono<Void> recordState(final int televisionId, final boolean powered, final LocalDateTime at) {
        return databaseClient.sql(RECORD_STATE)
            .bind(TELEVISION_ID, televisionId)
            .bind("powered", powered)
            .bind(AT, at)
            .fetch().rowsUpdated().then();
    }

    //the session of the television that has not ended, if any - at most one (the partial unique index of V1)
    public Mono<OpenSession> openSession(final int televisionId) {
        return databaseClient.sql(OPEN_SESSION)
            .bind(TELEVISION_ID, televisionId)
            .map(row -> new OpenSession(row.get("id", Long.class), row.get("last_seen_at", LocalDateTime.class)))
            .one();
    }

    public Mono<Void> write(final SessionWrite write) {
        return switch (write) {
            case Start start -> start(start);
            case Seen seen -> seen(seen);
            case End end -> end(end);
        };
    }

    private Mono<Void> start(final Start start) {
        return databaseClient.sql(START_SESSION)
            .bind(TELEVISION_ID, start.televisionId())
            .bind(AT, start.at())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> seen(final Seen seen) {
        return databaseClient.sql(SEEN)
            .bind(SESSION_ID, seen.sessionId())
            .bind(AT, seen.at())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> end(final End end) {
        return databaseClient.sql(END_SESSION)
            .bind(SESSION_ID, end.sessionId())
            .bind(AT, end.at())
            .fetch().rowsUpdated().then();
    }
}

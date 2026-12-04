package cloud.cholewa.media.tracking;

import io.r2dbc.spi.Readable;
import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * The usage reads of the televisions (HAS-535) on the tables of the tracker (HAS-534, V1). PostgreSQL only -
 * {@code TelevisionUsageRepositoryTest} runs them against a PostgreSQL in Docker. One statement a call, so a read holds a
 * connection of the pool of 2 for one round trip at a time.
 * <p>
 * The times are the local time of the house; a length is counted in the zone given ({@code AT TIME ZONE}), so an hour the
 * clocks skip or repeat is counted as it passed, and a session whose times are out of order (it started in the repeated
 * hour) counts as nothing, never below zero. A session that has not ended counts up to its last sight - one not seen for
 * longer than the gap is not known to go on (a Samsung without power reads FAILED), so it ends there too.
 */
@Repository
@RequiredArgsConstructor
public class TelevisionUsageRepository {

    private static final String STATE = """
        SELECT state.powered, state.changed_at, state.last_checked_at, current_session.started_at
        FROM television_state state
        LEFT JOIN television_session current_session
            ON current_session.television_id = state.television_id AND current_session.ended_at IS NULL
        WHERE state.television_id = :televisionId
        """;

    //the sessions with time in [start, end), the open one included; seconds is the whole session
    private static final String SESSIONS = """
        SELECT id, started_at, last_seen_at, ended_at,
               CAST(FLOOR(GREATEST(0, EXTRACT(EPOCH FROM
                   (COALESCE(ended_at, last_seen_at) AT TIME ZONE CAST(:zone AS TEXT))
                   - (started_at AT TIME ZONE CAST(:zone AS TEXT))))) AS BIGINT) AS seconds
        FROM television_session
        WHERE television_id = :televisionId
          AND started_at < :end
          AND (started_at >= :start OR COALESCE(ended_at, last_seen_at) > :start)
        ORDER BY started_at
        """;

    //every day of [start, end), a day without use included: the sessions split at midnight, the part of each that falls
    //in the day summed; a session counts on a day only with time on it
    private static final String DAYS = """
        WITH days AS (
            SELECT day AS day_start, day + INTERVAL '1 day' AS day_end
            FROM generate_series(CAST(:start AS TIMESTAMP), CAST(:end AS TIMESTAMP) - INTERVAL '1 day',
                                 INTERVAL '1 day') AS day
        ),
        sessions AS (
            SELECT started_at, COALESCE(ended_at, last_seen_at) AS ended_at
            FROM television_session
            WHERE television_id = :televisionId
              AND started_at < :end
              AND COALESCE(ended_at, last_seen_at) > :start
        ),
        parts AS (
            SELECT days.day_start,
                   GREATEST(0, EXTRACT(EPOCH FROM
                       (LEAST(sessions.ended_at, days.day_end) AT TIME ZONE CAST(:zone AS TEXT))
                       - (GREATEST(sessions.started_at, days.day_start) AT TIME ZONE CAST(:zone AS TEXT)))) AS part
            FROM days
            JOIN sessions ON sessions.started_at < days.day_end AND sessions.ended_at > days.day_start
        )
        SELECT CAST(days.day_start AS DATE) AS day,
               COUNT(parts.part) FILTER (WHERE parts.part > 0) AS sessions,
               CAST(FLOOR(COALESCE(SUM(parts.part), 0)) AS BIGINT) AS seconds
        FROM days
        LEFT JOIN parts ON parts.day_start = days.day_start
        GROUP BY days.day_start
        ORDER BY days.day_start
        """;

    private static final String TELEVISION_ID = "televisionId";
    private static final String START = "start";
    private static final String END = "end";
    private static final String ZONE = "zone";

    private final DatabaseClient databaseClient;

    //the stored state of a television with the start of its open session; empty before its first reading that answered
    public Mono<StoredState> state(final int televisionId) {
        return databaseClient.sql(STATE)
            .bind(TELEVISION_ID, televisionId)
            .map(row -> new StoredState(
                Boolean.TRUE.equals(row.get("powered", Boolean.class)),
                row.get("changed_at", LocalDateTime.class),
                row.get("last_checked_at", LocalDateTime.class),
                row.get("started_at", LocalDateTime.class)))
            .one();
    }

    //the sessions with time at or after start and before end, the earliest first
    public Flux<StoredSession> sessions(final int televisionId, final LocalDateTime start, final LocalDateTime end,
                                        final ZoneId zone) {
        return databaseClient.sql(SESSIONS)
            .bind(TELEVISION_ID, televisionId)
            .bind(START, start)
            .bind(END, end)
            .bind(ZONE, zone.getId())
            .map(TelevisionUsageRepository::session)
            .all();
    }

    //every day from the day of start to the day before end - both midnights of the house
    public Flux<TelevisionDayResponse> days(final int televisionId, final LocalDateTime start, final LocalDateTime end,
                                            final ZoneId zone) {
        return databaseClient.sql(DAYS)
            .bind(TELEVISION_ID, televisionId)
            .bind(START, start)
            .bind(END, end)
            .bind(ZONE, zone.getId())
            .map(TelevisionUsageRepository::day)
            .all();
    }

    private static StoredSession session(final Readable row) {
        return new StoredSession(
            row.get("id", Long.class),
            row.get("started_at", LocalDateTime.class),
            row.get("last_seen_at", LocalDateTime.class),
            row.get("ended_at", LocalDateTime.class),
            row.get("seconds", Long.class));
    }

    private static TelevisionDayResponse day(final Readable row) {
        return new TelevisionDayResponse(
            row.get("day", LocalDate.class),
            row.get("sessions", Long.class).intValue(),
            row.get("seconds", Long.class));
    }
}

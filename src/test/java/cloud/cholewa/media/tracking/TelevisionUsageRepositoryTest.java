package cloud.cholewa.media.tracking;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.r2dbc.test.autoconfigure.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

//HAS-535: the usage reads of the televisions against a PostgreSQL in Docker, on the tables the migrations of the service
//create - the time of a day split at midnight, a session not ended counted up to its last sight, the change of the
//clocks counted as it passed (AT TIME ZONE is PostgreSQL's). Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(TelevisionUsageRepository.class)
class TelevisionUsageRepositoryTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private static final int LG = 1;
    private static final int SAMSUNG = 2;
    private static final LocalDate DAY = LocalDate.of(2026, 12, 3);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private TelevisionUsageRepository sut;

    @Autowired
    private DatabaseClient databaseClient;

    @DynamicPropertySource
    static void connectToTheContainer(final DynamicPropertyRegistry registry) {
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://%s:%d/%s".formatted(
            POSTGRES.getHost(), POSTGRES.getMappedPort(5432), POSTGRES.getDatabaseName()));
        registry.add("spring.r2dbc.username", POSTGRES::getUsername);
        registry.add("spring.r2dbc.password", POSTGRES::getPassword);
    }

    @BeforeAll
    static void migrate() {
        Flyway.configure()
            .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
            .load()
            .migrate();
    }

    @BeforeEach
    void forgetEverything() {
        databaseClient.sql("DELETE FROM television_session").then().as(StepVerifier::create).verifyComplete();
        databaseClient.sql("DELETE FROM television_state").then().as(StepVerifier::create).verifyComplete();
    }

    @Test
    void should_read_the_stored_state() {
        databaseClient.sql("""
                INSERT INTO television_state (television_id, powered, changed_at, last_checked_at)
                VALUES (1, TRUE, '2026-12-03 18:00:00', '2026-12-03 19:00:15.5')""")
            .then().as(StepVerifier::create).verifyComplete();

        sut.state(LG).as(StepVerifier::create)
            .expectNext(new StoredState(true, at(18, 0), at(19, 0).plusSeconds(15).plusNanos(500_000_000), null))
            .verifyComplete();

        //the start of the open session joined; an ended one is not
        session(LG, at(17, 0), at(17, 30), at(17, 30));
        session(LG, at(18, 30), at(19, 0), null);
        sut.state(LG).as(StepVerifier::create)
            .expectNext(new StoredState(true, at(18, 0), at(19, 0).plusSeconds(15).plusNanos(500_000_000), at(18, 30)))
            .verifyComplete();
        sut.state(SAMSUNG).as(StepVerifier::create).verifyComplete();
    }

    //a session across midnight counts on both days; the open one up to its last sight; another television is not counted
    @Test
    void should_split_the_time_of_a_session_at_midnight() {
        session(LG, DAY.atTime(23, 30), DAY.plusDays(1).atTime(0, 45), DAY.plusDays(1).atTime(0, 45));
        session(LG, DAY.plusDays(1).atTime(20, 0), DAY.plusDays(1).atTime(20, 10), null);
        session(SAMSUNG, DAY.atTime(10, 0), DAY.atTime(12, 0), DAY.atTime(12, 0));

        sut.days(LG, DAY.minusDays(1).atStartOfDay(), DAY.plusDays(2).atStartOfDay(), ZONE).as(StepVerifier::create)
            .expectNext(new TelevisionDayResponse(DAY.minusDays(1), 0, 0))
            .expectNext(new TelevisionDayResponse(DAY, 1, 30 * 60))
            .expectNext(new TelevisionDayResponse(DAY.plusDays(1), 2, 45 * 60 + 10 * 60))
            .verifyComplete();
    }

    //the sessions with time in the period - one that started the day before included - each with its whole length
    @Test
    void should_read_the_sessions_with_time_in_the_period() {
        session(LG, DAY.minusDays(1).atTime(23, 30), DAY.atTime(0, 45), DAY.atTime(0, 45));
        session(LG, DAY.minusDays(1).atTime(20, 0), DAY.minusDays(1).atTime(21, 0), DAY.minusDays(1).atTime(21, 0));
        session(LG, DAY.atTime(20, 0), DAY.atTime(20, 10), null);
        session(LG, DAY.plusDays(1).atTime(8, 0), DAY.plusDays(1).atTime(9, 0), DAY.plusDays(1).atTime(9, 0));

        sut.sessions(LG, DAY.atStartOfDay(), DAY.plusDays(1).atStartOfDay(), ZONE)
            .map(session -> session.seconds() + "@" + session.startedAt() + (session.endedAt() == null ? " open" : ""))
            .as(StepVerifier::create)
            .expectNext(75 * 60 + "@" + DAY.minusDays(1).atTime(23, 30))
            .expectNext(10 * 60 + "@" + DAY.atTime(20, 0) + " open")
            .verifyComplete();
    }

    //the night the clocks go forward (2027-03-28, 02:00 is 03:00) has 23 hours: 01:30 - 03:30 is one hour
    @Test
    void should_count_the_hour_the_clocks_skip_as_it_passed() {
        final LocalDate spring = LocalDate.of(2027, 3, 28);
        session(LG, spring.atTime(1, 30), spring.atTime(3, 30), spring.atTime(3, 30));

        sut.days(LG, spring.atStartOfDay(), spring.plusDays(1).atStartOfDay(), ZONE).as(StepVerifier::create)
            .expectNext(new TelevisionDayResponse(spring, 1, 3600))
            .verifyComplete();
        sut.sessions(LG, spring.atStartOfDay(), spring.plusDays(1).atStartOfDay(), ZONE)
            .map(StoredSession::seconds)
            .as(StepVerifier::create)
            .expectNext(3600L)
            .verifyComplete();
    }

    //the night the clocks go back (2026-10-25) a session may read its end before its start: it counts as nothing
    @Test
    void should_never_count_below_zero() {
        final LocalDate autumn = LocalDate.of(2026, 10, 25);
        session(LG, autumn.atTime(2, 50), autumn.atTime(2, 10), autumn.atTime(2, 10));

        sut.days(LG, autumn.atStartOfDay(), autumn.plusDays(1).atStartOfDay(), ZONE).as(StepVerifier::create)
            .expectNext(new TelevisionDayResponse(autumn, 0, 0))
            .verifyComplete();
    }

    private void session(final int televisionId, final LocalDateTime startedAt, final LocalDateTime lastSeenAt,
                         final LocalDateTime endedAt) {
        final GenericExecuteSpec insert = databaseClient.sql("""
                INSERT INTO television_session (television_id, started_at, last_seen_at, ended_at)
                VALUES (:televisionId, :startedAt, :lastSeenAt, :endedAt)""")
            .bind("televisionId", televisionId)
            .bind("startedAt", startedAt)
            .bind("lastSeenAt", lastSeenAt);
        (endedAt == null ? insert.bindNull("endedAt", LocalDateTime.class) : insert.bind("endedAt", endedAt))
            .then().as(StepVerifier::create).verifyComplete();
    }

    private static LocalDateTime at(final int hour, final int minute) {
        return DAY.atTime(hour, minute);
    }
}

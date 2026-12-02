package cloud.cholewa.media.tracking;

import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Seen;
import cloud.cholewa.media.tracking.SessionWrite.Start;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.r2dbc.test.autoconfigure.DataR2dbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import reactor.test.StepVerifier;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

//The SQL of the state (HAS-534, V1) is PostgreSQL's own (ON CONFLICT, IS DISTINCT FROM, a partial unique index), so it
//runs against a PostgreSQL in Docker on the tables the migration of the service creates - the setup of the repository
//tests of aircon-service. Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(TelevisionStateRepository.class)
class TelevisionStateRepositoryTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 2, 18, 30, 15, 123456000);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private TelevisionStateRepository sut;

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
    void forgetTheTelevisions() {
        databaseClient.sql("DELETE FROM television_state").then().as(StepVerifier::create).verifyComplete();
        databaseClient.sql("DELETE FROM television_session").then().as(StepVerifier::create).verifyComplete();
    }

    //one row a television: the same state moves last_checked_at only, a changed state changed_at too
    @Test
    void should_move_changed_at_only_when_the_state_changed() {
        sut.recordState(1, true, AT).as(StepVerifier::create).verifyComplete();
        sut.recordState(1, true, AT.plusSeconds(30)).as(StepVerifier::create).verifyComplete();
        assertThat(state(1)).isEqualTo(Map.of("powered", true, "changed_at", AT, "last_checked_at", AT.plusSeconds(30)));

        sut.recordState(1, false, AT.plusSeconds(60)).as(StepVerifier::create).verifyComplete();
        assertThat(state(1)).isEqualTo(Map.of("powered", false, "changed_at", AT.plusSeconds(60),
            "last_checked_at", AT.plusSeconds(60)));
        assertThat(count("television_state")).isEqualTo(1L);
    }

    @Test
    void should_keep_a_row_for_every_television() {
        sut.recordState(1, true, AT).as(StepVerifier::create).verifyComplete();
        sut.recordState(2, false, AT).as(StepVerifier::create).verifyComplete();

        assertThat(state(1)).containsEntry("powered", true);
        assertThat(state(2)).containsEntry("powered", false);
    }

    //a session started, seen again and ended - read back as it was written
    @Test
    void should_start_see_and_end_a_session() {
        sut.write(new Start(1, AT)).as(StepVerifier::create).verifyComplete();
        final OpenSession open = sut.openSession(1).block();
        assertThat(open).isNotNull();
        assertThat(open.lastSeenAt()).isEqualTo(AT);

        sut.write(new Seen(open.id(), AT.plusSeconds(30))).as(StepVerifier::create).verifyComplete();
        sut.openSession(1).as(StepVerifier::create)
            .expectNext(new OpenSession(open.id(), AT.plusSeconds(30)))
            .verifyComplete();

        sut.write(new End(open.id(), AT.plusSeconds(60))).as(StepVerifier::create).verifyComplete();
        sut.openSession(1).as(StepVerifier::create).verifyComplete();
        assertThat(sessions(1)).containsExactly(session(AT, AT.plusSeconds(30), AT.plusSeconds(60)));
    }

    //an ended session is history: a late sight or end moves nothing
    @Test
    void should_never_move_an_ended_session() {
        sut.write(new Start(1, AT)).as(StepVerifier::create).verifyComplete();
        final long id = sut.openSession(1).map(OpenSession::id).block();
        sut.write(new End(id, AT.plusSeconds(30))).as(StepVerifier::create).verifyComplete();

        sut.write(new Seen(id, AT.plusSeconds(60))).as(StepVerifier::create).verifyComplete();
        sut.write(new End(id, AT.plusSeconds(90))).as(StepVerifier::create).verifyComplete();

        assertThat(sessions(1)).containsExactly(session(AT, AT, AT.plusSeconds(30)));
    }

    @Test
    void should_open_a_session_of_each_television_on_its_own() {
        sut.write(new Start(1, AT)).as(StepVerifier::create).verifyComplete();
        sut.write(new Start(2, AT.plusSeconds(5))).as(StepVerifier::create).verifyComplete();

        sut.openSession(2).map(OpenSession::lastSeenAt).as(StepVerifier::create)
            .expectNext(AT.plusSeconds(5))
            .verifyComplete();
        sut.openSession(3).as(StepVerifier::create).verifyComplete();
    }

    //at most one open session a television - the partial unique index of V1
    @Test
    void should_refuse_a_second_open_session_of_a_television() {
        sut.write(new Start(1, AT)).as(StepVerifier::create).verifyComplete();

        sut.write(new Start(1, AT.plusSeconds(30))).as(StepVerifier::create)
            .verifyError(DataIntegrityViolationException.class);
    }

    private Map<String, Object> state(final int televisionId) {
        return databaseClient.sql("SELECT powered, changed_at, last_checked_at FROM television_state"
                + " WHERE television_id = :televisionId")
            .bind("televisionId", televisionId)
            .fetch().one().block();
    }

    private long count(final String table) {
        return databaseClient.sql("SELECT count(*) AS rows FROM " + table)
            .map(row -> row.get("rows", Long.class))
            .one().block();
    }

    private List<Map<String, Object>> sessions(final int televisionId) {
        return databaseClient.sql("SELECT started_at, last_seen_at, ended_at FROM television_session"
                + " WHERE television_id = :televisionId ORDER BY id")
            .bind("televisionId", televisionId)
            .fetch().all().collectList().block();
    }

    private static Map<String, Object> session(final LocalDateTime startedAt, final LocalDateTime lastSeenAt,
                                               final LocalDateTime endedAt) {
        final Map<String, Object> session = new HashMap<>();
        session.put("started_at", startedAt);
        session.put("last_seen_at", lastSeenAt);
        session.put("ended_at", endedAt);
        return session;
    }
}

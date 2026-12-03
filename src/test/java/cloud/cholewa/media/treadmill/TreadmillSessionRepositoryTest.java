package cloud.cholewa.media.treadmill;

import cloud.cholewa.media.treadmill.TreadmillSessionWrite.End;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Seen;
import cloud.cholewa.media.treadmill.TreadmillSessionWrite.Start;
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

import static org.assertj.core.api.Assertions.assertThat;

//The SQL of the sessions of the treadmill (HAS-540, V2) against a PostgreSQL in Docker, on the tables the migrations of
//the service create (the partial unique index on a constant is PostgreSQL's). Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(TreadmillSessionRepository.class)
class TreadmillSessionRepositoryTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 15, 123456000);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private TreadmillSessionRepository sut;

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
    void forgetTheSessions() {
        databaseClient.sql("DELETE FROM treadmill_session").then().as(StepVerifier::create).verifyComplete();
    }

    //a session started, seen twice with the energy added, ended - read back as it was written
    @Test
    void should_start_see_and_end_a_session() {
        sut.write(new Start(AT, 1000.5)).as(StepVerifier::create).verifyComplete();
        final OpenTreadmillSession open = sut.openSession().block();
        assertThat(open).isNotNull()
            .usingRecursiveComparison().ignoringFields("id")
            .isEqualTo(new OpenTreadmillSession(0, AT, AT, 1000.5));

        sut.write(new Seen(open.id(), AT.plusSeconds(10), 1.25, 1001.75)).as(StepVerifier::create).verifyComplete();
        sut.write(new Seen(open.id(), AT.plusSeconds(20), 0.5, 1002.25)).as(StepVerifier::create).verifyComplete();
        sut.openSession().as(StepVerifier::create)
            .expectNext(new OpenTreadmillSession(open.id(), AT, AT.plusSeconds(20), 1002.25))
            .verifyComplete();

        sut.write(new End(open.id(), AT.plusSeconds(20))).as(StepVerifier::create).verifyComplete();
        sut.openSession().as(StepVerifier::create).verifyComplete();
        sut.sessions(AT.minusHours(1), AT.plusHours(1)).as(StepVerifier::create)
            .expectNext(new TreadmillSession(open.id(), AT, AT.plusSeconds(20), AT.plusSeconds(20), 1.75))
            .verifyComplete();
    }

    //an ended session is history: a late sight or end moves nothing
    @Test
    void should_never_move_an_ended_session() {
        sut.write(new Start(AT, 1000.0)).as(StepVerifier::create).verifyComplete();
        final long id = sut.openSession().map(OpenTreadmillSession::id).block();
        sut.write(new End(id, AT)).as(StepVerifier::create).verifyComplete();

        sut.write(new Seen(id, AT.plusSeconds(10), 5.0, 1005.0)).as(StepVerifier::create).verifyComplete();
        sut.write(new End(id, AT.plusSeconds(10))).as(StepVerifier::create).verifyComplete();

        sut.sessions(AT.minusHours(1), AT.plusHours(1)).as(StepVerifier::create)
            .expectNext(new TreadmillSession(id, AT, AT, AT, 0.0))
            .verifyComplete();
    }

    //at most one open session - the partial unique index of V2
    @Test
    void should_refuse_a_second_open_session() {
        sut.write(new Start(AT, 1000.0)).as(StepVerifier::create).verifyComplete();

        sut.write(new Start(AT.plusSeconds(10), 1000.0)).as(StepVerifier::create)
            .verifyError(DataIntegrityViolationException.class);
    }

    //the sessions that started within the period - from included, to not - the earliest first, the open one included
    @Test
    void should_read_the_sessions_that_started_within_a_period() {
        final LocalDateTime day = LocalDateTime.of(2026, 12, 3, 0, 0);
        startAndEnd(day.minusSeconds(1));
        startAndEnd(day.plusHours(20));
        startAndEnd(day);
        sut.write(new Start(day.plusDays(1).minusSeconds(1), 1000.0)).as(StepVerifier::create).verifyComplete();

        sut.sessions(day, day.plusDays(1)).map(TreadmillSession::startedAt).as(StepVerifier::create)
            .expectNext(day, day.plusHours(20), day.plusDays(1).minusSeconds(1))
            .verifyComplete();
    }

    private void startAndEnd(final LocalDateTime at) {
        sut.write(new Start(at, 1000.0)).as(StepVerifier::create).verifyComplete();
        final long id = sut.openSession().map(OpenTreadmillSession::id).block();
        sut.write(new End(id, at.plusMinutes(30))).as(StepVerifier::create).verifyComplete();
    }
}

package cloud.cholewa.media.treadmill;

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

//The SQL of the television rule of the treadmill (HAS-538, V3; the phase of HAS-584, V4) against a PostgreSQL in Docker,
//on the row the migration inserts. Without a Docker the test fails
@DataR2dbcTest
@Testcontainers
@ActiveProfiles("test")
@Import(TreadmillRuleRepository.class)
class TreadmillRuleRepositoryTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 3, 19, 0, 15, 123456000);
    private static final RuleState FIRST = new RuleState(true, null, RulePhase.IDLE, null, null);

    @Container
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private TreadmillRuleRepository sut;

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

    //back to the row as V3 inserts it
    @BeforeEach
    void startFromTheMigration() {
        databaseClient.sql("""
                UPDATE treadmill_rule
                SET automation = TRUE, last_output = NULL, phase = 'idle', started_at = NULL, last_working_at = NULL
                """)
            .then().as(StepVerifier::create).verifyComplete();
    }

    //the switch on by default, no reading yet, idle
    @Test
    void should_start_with_the_rule_switched_on_and_idle() {
        sut.state().as(StepVerifier::create)
            .expectNext(FIRST)
            .verifyComplete();
    }

    //every phase is stored and read back as it was written - the one of V4 too (the plug after its television)
    @Test
    void should_save_the_state_of_the_rule() {
        for (final RulePhase phase : new RulePhase[]{RulePhase.WAKING, RulePhase.SWITCHING_INPUT, RulePhase.FOLLOWING,
            RulePhase.INPUT_FAILED, RulePhase.SWITCHING_PLUG_OFF}) {
            final RuleState state = new RuleState(true, true, phase, AT, AT.plusMinutes(3));
            sut.save(state).as(StepVerifier::create).verifyComplete();
            sut.state().as(StepVerifier::create).expectNext(state).verifyComplete();
        }

        final RuleState idle = new RuleState(true, false, RulePhase.IDLE, null, null);
        sut.save(idle).as(StepVerifier::create).verifyComplete();
        sut.state().as(StepVerifier::create).expectNext(idle).verifyComplete();
    }

    //switched off, a rule in progress ends; switched on again, nothing starts by itself
    @Test
    void should_end_a_rule_in_progress_when_switched_off() {
        sut.save(new RuleState(true, true, RulePhase.FOLLOWING, AT, AT)).as(StepVerifier::create).verifyComplete();

        sut.switchAutomation(false).as(StepVerifier::create)
            .expectNext(new RuleState(false, true, RulePhase.IDLE, null, null))
            .verifyComplete();
        sut.switchAutomation(true).as(StepVerifier::create)
            .expectNext(new RuleState(true, true, RulePhase.IDLE, null, null))
            .verifyComplete();
    }

    //switched on again, a rule in progress goes on
    @Test
    void should_keep_a_rule_in_progress_when_switched_on() {
        final RuleState following = new RuleState(true, true, RulePhase.FOLLOWING, AT, AT);
        sut.save(following).as(StepVerifier::create).verifyComplete();

        sut.switchAutomation(true).as(StepVerifier::create).expectNext(following).verifyComplete();
    }

    //a pass that read the switch on before it was switched off never starts the rule again - only the last output moves
    @Test
    void should_keep_a_rule_switched_off_idle_whatever_a_pass_writes() {
        sut.switchAutomation(false).as(StepVerifier::create).expectNextCount(1).verifyComplete();

        sut.save(new RuleState(true, true, RulePhase.SWITCHING_INPUT, AT, AT)).as(StepVerifier::create).verifyComplete();

        sut.state().as(StepVerifier::create)
            .expectNext(new RuleState(false, true, RulePhase.IDLE, null, null))
            .verifyComplete();
    }

    //one row, its times kept with its phase
    @Test
    void should_refuse_a_second_row_and_a_phase_without_its_times() {
        databaseClient.sql("INSERT INTO treadmill_rule (id, automation, phase) VALUES (2, TRUE, 'idle')")
            .then().as(StepVerifier::create).verifyError(DataIntegrityViolationException.class);
        databaseClient.sql("UPDATE treadmill_rule SET phase = 'switching_plug_off'")
            .then().as(StepVerifier::create).verifyError(DataIntegrityViolationException.class);
        databaseClient.sql("UPDATE treadmill_rule SET phase = 'following'")
            .then().as(StepVerifier::create).verifyError(DataIntegrityViolationException.class);
        databaseClient.sql("UPDATE treadmill_rule SET phase = 'asleep'")
            .then().as(StepVerifier::create).verifyError(DataIntegrityViolationException.class);
    }
}

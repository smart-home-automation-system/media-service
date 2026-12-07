package cloud.cholewa.media;

import cloud.cholewa.commons.database.DatabaseProperties;
import cloud.cholewa.media.config.AmplifiersProperties;
import cloud.cholewa.media.config.AmplifiersProperties.Amplifier;
import cloud.cholewa.media.config.AmplifiersProperties.AmplifierVendor;
import cloud.cholewa.media.config.TreadmillProperties;
import cloud.cholewa.shelly.http.ShellyRpcClient;
import cloud.cholewa.shelly.http.ShellyTimeouts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.zalando.logbook.BodyFilter;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class MediaServiceApplicationTest {

    @Autowired
    private Environment environment;

    @Autowired
    private DatabaseProperties databaseProperties;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private TreadmillProperties treadmillProperties;

    @Autowired
    private AmplifiersProperties amplifiersProperties;

    @Autowired
    private ShellyTimeouts shellyTimeouts;

    //every body filter of the context - Logbook merges them all
    @Autowired
    private List<BodyFilter> bodyFilters;

    @Test
    void contextLoads() {
    }

    //the cluster ports of every service and the probe groups the manifest asks for - a 404 on the readiness path
    //crash-loops the pod
    @Test
    void should_listen_on_the_cluster_ports_with_the_probes() {
        assertThat(environment.getProperty("server.port")).isEqualTo("6200");
        assertThat(environment.getProperty("management.server.port")).isEqualTo("8200");
        assertThat(environment.getProperty("management.endpoint.health.probes.enabled", Boolean.class)).isTrue();
        assertThat(environment.getProperty("management.endpoints.web.exposure.include"))
            .isEqualTo("health,info,prometheus");
        assertThat(environment.getProperty("spring.webflux.base-path")).isEqualTo("/home/media");
    }

    //the address of the amplifier has no default: the start is refused without the variable (HAS-515), and a context test
    //points it at an address nothing listens on
    @Test
    void should_require_the_address_of_the_amplifier() {
        assertThat(environment.getProperty("cholewa.required-properties[0].property")).isEqualTo("media.amplifier.address");
        assertThat(environment.getProperty("cholewa.required-properties[0].variable")).isEqualTo("amplifier-address");
        assertThat(environment.getProperty("media.amplifier.address")).isEqualTo("localhost:1");
        assertThat(environment.getProperty("media.amplifier.timeout")).isEqualTo("PT5S");
        assertThat(environment.getProperty("internal.service.database")).isEqualTo("http://localhost:1");
    }

    //the address of the Denon has no default: the start is refused without the variable (HAS-579), and a context test
    //points it at an address nothing listens on
    @Test
    void should_require_the_address_of_the_denon() {
        assertThat(environment.getProperty("cholewa.required-properties[9].property"))
            .isEqualTo("media.amplifiers[0].address");
        assertThat(environment.getProperty("cholewa.required-properties[9].variable")).isEqualTo("amplifier-denon-address");
        assertThat(amplifiersProperties.amplifiers())
            .containsExactly(new Amplifier(1, AmplifierVendor.DENON, "localhost:1", Duration.ofSeconds(5)));
    }

    //the address, the fingerprint and the client key of the LG have no default: the start is refused without the
    //variables (HAS-533), and a context test points the television at an address nothing listens on
    @Test
    void should_require_what_reaches_the_lg_television() {
        assertThat(environment.getProperty("cholewa.required-properties[1].property"))
            .isEqualTo("media.televisions[0].address");
        assertThat(environment.getProperty("cholewa.required-properties[1].variable"))
            .isEqualTo("television-bedroom-address");
        assertThat(environment.getProperty("cholewa.required-properties[2].property"))
            .isEqualTo("media.televisions[0].fingerprint");
        assertThat(environment.getProperty("cholewa.required-properties[2].variable"))
            .isEqualTo("television-bedroom-fingerprint");
        assertThat(environment.getProperty("cholewa.required-properties[3].property"))
            .isEqualTo("media.televisions[0].client-key");
        assertThat(environment.getProperty("cholewa.required-properties[3].variable")).isEqualTo("television-client-key");
        assertThat(environment.getProperty("media.televisions[0].address")).isEqualTo("localhost:1");
        assertThat(environment.getProperty("media.televisions[0].timeout")).isEqualTo("PT5S");
    }

    //the Samsung of the sanctum: its address (HAS-542), the fingerprint of its IP Control certificate and the token of
    //its pairing (HAS-578) have no default - the start is refused without them
    @Test
    void should_require_what_reaches_the_samsung_television() {
        assertThat(environment.getProperty("cholewa.required-properties[4].property"))
            .isEqualTo("media.televisions[1].address");
        assertThat(environment.getProperty("cholewa.required-properties[4].variable"))
            .isEqualTo("television-sanctum-address");
        assertThat(environment.getProperty("cholewa.required-properties[5].property"))
            .isEqualTo("media.televisions[1].fingerprint");
        assertThat(environment.getProperty("cholewa.required-properties[5].variable"))
            .isEqualTo("television-sanctum-fingerprint");
        assertThat(environment.getProperty("cholewa.required-properties[6].property"))
            .isEqualTo("media.televisions[1].token");
        assertThat(environment.getProperty("cholewa.required-properties[6].variable"))
            .isEqualTo("television-sanctum-token");
        assertThat(environment.getProperty("media.televisions[1].vendor")).isEqualTo("samsung");
        assertThat(environment.getProperty("media.televisions[1].address")).isEqualTo("localhost:1");
    }

    //the token of the IP Control of the Samsung travels in the body of every command and Logbook logs whole bodies at
    //trace: its field is masked (HAS-578)
    @Test
    void should_mask_the_token_of_the_samsung_in_the_logged_bodies() {
        final String body = """
            {"jsonrpc":"2.0","id":1,"method":"powerControl","params":{"AccessToken":"secret-token","power":"powerOff"}}""";

        final String logged = bodyFilters.stream().reduce(BodyFilter::merge).orElseThrow()
            .filter("application/json", body);

        assertThat(logged).doesNotContain("secret-token").contains("powerOff");
    }

    //the pool is this service's share of the 47 connections of the managed database (HAS-534); a lost or mistyped key
    //falls back to the library default without a sound
    @Test
    void should_keep_the_connection_pool_at_its_share_of_the_database_budget() {
        assertThat(databaseProperties.pool().maxSize()).isEqualTo(2);
    }

    //the password of the database has no default: the start is refused without it (HAS-534); Flyway is off in a context
    //test
    @Test
    void should_require_the_password_of_the_database() {
        assertThat(environment.getProperty("cholewa.required-properties[7].property")).isEqualTo("database.password");
        assertThat(environment.getProperty("cholewa.required-properties[7].variable")).isEqualTo("database-password");
        assertThat(environment.getProperty("spring.flyway.enabled", Boolean.class)).isFalse();
    }

    //the address of the plug of the treadmill has no default: the start is refused without it (HAS-540), a context test
    //points it at an address nothing listens on; the thresholds of HAS-532, the television rule of HAS-538 and what the
    //jar runs with since HAS-584 - the television off after 5 minutes, the belt certainly standing below 8 W; a WARN of
    //the plug after 3 failed readings in a row since HAS-582
    @Test
    void should_require_the_address_of_the_plug_of_the_treadmill() {
        assertThat(environment.getProperty("cholewa.required-properties[8].property")).isEqualTo("media.treadmill.address");
        assertThat(environment.getProperty("cholewa.required-properties[8].variable")).isEqualTo("treadmill-address");
        assertThat(treadmillProperties).isEqualTo(new TreadmillProperties("localhost:1", 20.0, Duration.ofMinutes(3), 1, "HDMI_2", Duration.ofMinutes(5), 8.0, 3));
    }

    //HAS-582: the default the jar runs with (the manifest does not set it) - 30 s without the plug before a WARN; about
    //10 single readings a night fail and the next one answers
    @Test
    void should_warn_of_the_plug_of_the_treadmill_after_three_failed_readings_in_a_row() {
        assertThat(treadmillProperties.failuresBeforeWarn()).isEqualTo(3);
    }

    //a whole call of the plug fits the limit of the pass of the tracker of the treadmill (checked at the start too)
    @Test
    void should_bound_a_call_of_the_plug_below_the_pass_of_the_treadmill() {
        assertThat(shellyTimeouts).isEqualTo(new ShellyTimeouts(Duration.ofSeconds(2), Duration.ofSeconds(4)));
        assertThat(applicationContext.getBeanNamesForType(ShellyRpcClient.class)).hasSize(1);
    }

    //a context of a test must not read the televisions nor write the database
    @Test
    void should_schedule_nothing_under_the_test_profile() {
        assertThat(applicationContext.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
    }

    //the scheduler of cholewa-commons >= 1.11.0 (HAS-300): the tracker of the televisions runs on it
    @Test
    void should_give_the_scheduled_tasks_a_pool() {
        assertThat(environment.getProperty("spring.task.scheduling.pool.size", Integer.class)).isEqualTo(10);
    }

    //every trace is kept: the trace in the logs is the only record of a request
    @Test
    void should_sample_every_trace() {
        assertThat(environment.getProperty("management.tracing.sampling.probability", Double.class)).isEqualTo(1.0);
        assertThat(environment.getProperty("spring.reactor.context-propagation")).isEqualTo("auto");
    }
}

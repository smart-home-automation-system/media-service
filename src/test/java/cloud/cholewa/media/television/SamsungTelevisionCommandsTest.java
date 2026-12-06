package cloud.cholewa.media.television;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.error.TelevisionException;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.ServerSocket;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-578: powerControl over Samsung IP Control against a fake Samsung - a MockWebServer over TLS with a self-signed
//certificate, answering what the television of the sanctum answered on 2026-12-06 (HAS-577). Never the television of the
//house
class SamsungTelevisionCommandsTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final String TOKEN = "test-token-of-the-ip-control-pairing";
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final HeldCertificate CERTIFICATE = new HeldCertificate.Builder()
        .commonName("Samsung IP Control G2")
        .build();

    private final ListAppender<ILoggingEvent> commandsLog = new ListAppender<>();
    private MockWebServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.useHttps(new HandshakeCertificates.Builder().heldCertificate(CERTIFICATE).build().sslSocketFactory());
        server.start();
        commandsLog.start();
        ((Logger) LoggerFactory.getLogger(SamsungTelevisionCommands.class)).addAppender(commandsLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(SamsungTelevisionCommands.class)).detachAppender(commandsLog);
        server.close();
    }

    private static Television samsung(final String fingerprint) {
        return new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, "localhost:8001", fingerprint, null, TOKEN,
            TIMEOUT);
    }

    private static String fingerprintOf(final HeldCertificate certificate) {
        try {
            return HexFormat.ofDelimiter(":").withUpperCase().formatHex(
                MessageDigest.getInstance("SHA-256").digest(certificate.certificate().getEncoded()));
        } catch (NoSuchAlgorithmException | CertificateEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private StepVerifier.FirstStep<Void> power(final boolean on) {
        return power(samsung(fingerprintOf(CERTIFICATE)), server.getPort(), on);
    }

    private static StepVerifier.FirstStep<Void> power(final Television television, final int port, final boolean on) {
        final SamsungTelevisionCommands commands = new SamsungTelevisionCommands(
            new TelevisionProperties(List.of(television)), WebClient.builder(), JSON_MAPPER, port);
        return commands.power(television, on).as(StepVerifier::create);
    }

    private void answer(final int code, final String body) {
        server.enqueue(new MockResponse.Builder().code(code).addHeader("Content-Type", "application/json")
            .body(body).build());
    }

    private void assertTokenNeverLogged() {
        assertThat(commandsLog.list).extracting(ILoggingEvent::getFormattedMessage)
            .noneMatch(line -> line.contains(TOKEN));
    }

    @Test
    void should_switch_off_with_one_power_control() throws InterruptedException {
        answer(200, """
            {"jsonrpc":"2.0","id":1,"result":{"power":"powerOff"}}""");

        power(false).verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getTarget()).isEqualTo("/");
        assertThat(request.getHeaders().get("Accept")).isEqualTo("application/json");
        assertThat(request.getHeaders().get("Content-Type")).startsWith("application/json");
        //the television reads header names case-sensitively: Host and Content-Length exactly (seen on 2026-12-06)
        assertThat(request.getHeaders().toString())
            .contains("Host: " + server.getHostName() + ":" + server.getPort())
            .contains("Content-Length: " + request.getBody().size())
            .doesNotContainPattern("(?m)^host:")
            .doesNotContainPattern("(?m)^content-length:");
        final JsonNode call = JSON_MAPPER.readTree(request.getBody().utf8());
        assertThat(call.path("jsonrpc").stringValue()).isEqualTo("2.0");
        assertThat(call.path("method").stringValue()).isEqualTo("powerControl");
        assertThat(call.path("params").path("power").stringValue()).isEqualTo("powerOff");
        assertThat(call.path("params").path("AccessToken").stringValue()).isEqualTo(TOKEN);
        assertThat(server.getRequestCount()).isEqualTo(1);
        assertTokenNeverLogged();
    }

    //the Samsung takes powerOn from standby (HAS-577) - no wake
    @Test
    void should_switch_on_with_one_power_control() throws InterruptedException {
        answer(200, """
            {"jsonrpc":"2.0","id":1,"result":{"power":"powerOn"}}""");

        power(true).verifyComplete();

        final JsonNode call = JSON_MAPPER.readTree(server.takeRequest().getBody().utf8());
        assertThat(call.path("params").path("power").stringValue()).isEqualTo("powerOn");
    }

    //a wrong or revoked token: HTTP 200 with a bare -32700, no JSON-RPC envelope (HAS-577)
    @Test
    void should_tell_a_lost_pairing() {
        answer(200, """
            {"code":-32700,"message":"Parse error"}""");

        power(false).expectError(TelevisionException.PairingLost.class).verify();

        assertThat(commandsLog.list).anySatisfy(line -> {
            assertThat(line.getLevel()).isEqualTo(Level.WARN);
            assertThat(line.getFormattedMessage()).contains("pair it again");
        });
        assertTokenNeverLogged();
    }

    //never retried: one call whatever the answer
    @ParameterizedTest
    @ValueSource(strings = {
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"power\":\"powerOn\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":1,\"error\":{\"code\":-32601,\"message\":\"Method not found\"}}",
        "{}",
        "<html>not json</html>"})
    void should_refuse_an_answer_that_is_not_the_command_carried_out(final String body) {
        answer(200, body);

        power(false).expectError(TelevisionException.Refused.class).verify();

        assertThat(server.getRequestCount()).isEqualTo(1);
        assertThat(commandsLog.list).anySatisfy(line -> assertThat(line.getLevel()).isEqualTo(Level.WARN));
    }

    //without Accept: application/json the television answers 400 with an empty body (HAS-577)
    @Test
    void should_refuse_another_status() {
        answer(400, "");

        power(false).expectError(TelevisionException.Refused.class).verify();
    }

    @Test
    void should_refuse_an_empty_answer() {
        answer(200, "");

        power(false).expectError(TelevisionException.Refused.class).verify();
    }

    //written and unanswered in time - it may have been carried out
    @Test
    void should_time_out_a_television_that_does_not_answer() {
        server.enqueue(new MockResponse.Builder().body("{}")
            .headersDelay(TIMEOUT.toMillis() * 3, TimeUnit.MILLISECONDS).build());

        power(false).expectError(TelevisionException.Timeout.class).verify(TIMEOUT.multipliedBy(5));
    }

    //a Samsung without power or off the network: nothing was sent - DEBUG, no WARN
    @Test
    void should_tell_a_television_not_reached() throws IOException {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        power(samsung(fingerprintOf(CERTIFICATE)), closedPort, false)
            .expectError(TelevisionException.Unavailable.class).verify();

        assertThat(commandsLog.list).noneSatisfy(line -> assertThat(line.getLevel()).isEqualTo(Level.WARN));
    }

    //a television that takes the connection and never answers the handshake: nothing was sent
    @Test
    void should_tell_a_television_that_never_finishes_the_handshake() throws IOException {
        try (ServerSocket silent = new ServerSocket(0)) {
            power(samsung(fingerprintOf(CERTIFICATE)), silent.getLocalPort(), false)
                .expectError(TelevisionException.Unavailable.class).verify(TIMEOUT.multipliedBy(5));
        }
    }

    //the certificate names "Samsung IP Control G2", reached at localhost: the pinned fingerprint alone decides
    @Test
    void should_refuse_a_certificate_that_is_not_the_pinned_one() {
        final HeldCertificate another = new HeldCertificate.Builder().commonName("another").build();

        power(samsung(fingerprintOf(another)), server.getPort(), false)
            .expectError(TelevisionException.Refused.class).verify();

        assertThat(server.getRequestCount()).isZero();
    }

    //the address carries the port of the REST reading; IP Control has a port of its own
    @Test
    void should_reach_ip_control_on_its_own_port() {
        assertThat(SamsungTelevisionCommands.uriOf("192.0.2.16:8001", SamsungTelevisionCommands.IP_CONTROL_PORT))
            .hasToString("https://192.0.2.16:1516");
        assertThat(SamsungTelevisionCommands.uriOf("192.0.2.16", SamsungTelevisionCommands.IP_CONTROL_PORT))
            .hasToString("https://192.0.2.16:1516");
    }
}

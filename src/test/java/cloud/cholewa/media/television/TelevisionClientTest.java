package cloud.cholewa.media.television;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import cloud.cholewa.media.television.TelevisionReading.TelevisionState;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okhttp3.tls.HandshakeCertificates;
import okhttp3.tls.HeldCertificate;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.time.Duration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-533: one short SSAP session per reading against a fake television - a MockWebServer over TLS with a self-signed
//certificate that names another host, upgraded to a WebSocket. Never the television of the house
class TelevisionClientTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final String CLIENT_KEY = "the-client-key";
    private static final String REGISTER = "register";
    private static final String REGISTERED = """
        {"type":"registered","id":"%s","payload":{"client-key":"the-client-key"}}""";
    private static final String ACTIVE = """
        {"type":"response","id":"%s","payload":{"returnValue":true,"state":"Active"}}""";
    private static final String HDMI_2 = """
        {"type":"response","id":"%s","payload":{"returnValue":true,"appId":"com.webos.app.hdmi2","windowId":""}}""";
    private static final String CLOSE = "close";

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();
    private static final HeldCertificate CERTIFICATE = new HeldCertificate.Builder()
        .commonName("LG_TV_test")
        .addSubjectAlternativeName("lg-television.invalid")
        .build();

    private final ListAppender<ILoggingEvent> clientLog = new ListAppender<>();
    private MockWebServer server;
    private FakeTelevision television;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.useHttps(new HandshakeCertificates.Builder().heldCertificate(CERTIFICATE).build().sslSocketFactory());
        server.start();
        television = new FakeTelevision();
        clientLog.start();
        ((Logger) LoggerFactory.getLogger(TelevisionClient.class)).addAppender(clientLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(TelevisionClient.class)).detachAppender(clientLog);
        server.close();
    }

    private static Television televisionAt(final String address, final String fingerprint) {
        return new Television(1, TelevisionVendor.LG, RoomName.BEDROOM, address, fingerprint, CLIENT_KEY, TIMEOUT);
    }

    private static String fingerprintOf(final HeldCertificate certificate) {
        try {
            return HexFormat.ofDelimiter(":").withUpperCase().formatHex(
                MessageDigest.getInstance("SHA-256").digest(certificate.certificate().getEncoded()));
        } catch (NoSuchAlgorithmException | CertificateEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private TelevisionReading read() {
        final Television pinned = televisionAt("localhost:" + server.getPort(), fingerprintOf(CERTIFICATE));
        return read(pinned);
    }

    private static TelevisionReading read(final Television pinned) {
        final TelevisionClient client = new TelevisionClient(new TelevisionProperties(List.of(pinned)), JSON_MAPPER);
        final TelevisionReading[] reading = new TelevisionReading[1];
        client.read(pinned).as(StepVerifier::create)
            .consumeNextWith(next -> reading[0] = next)
            .verifyComplete();
        return reading[0];
    }

    private void upgrade() {
        server.enqueue(new MockResponse.Builder().webSocketUpgrade(television).build());
    }

    private List<Level> levels() {
        return clientLog.list.stream().map(ILoggingEvent::getLevel).toList();
    }

    //the certificate names lg-television.invalid, reached at localhost: the pinned fingerprint alone decides
    @Test
    void should_read_on_with_the_input_on_screen() {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, ACTIVE)
            .answer(TelevisionClient.FOREGROUND_APP, HDMI_2);
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.on("HDMI_2"));

        assertThat(television.received).extracting(message -> message.path("type").stringValue())
            .containsExactly("register", "request", "request");
        final JsonNode registration = television.received.getFirst().path("payload");
        assertThat(registration.path("client-key").stringValue()).isEqualTo(CLIENT_KEY);
        assertThat(registration.path("pairingType").stringValue()).isEqualTo("PROMPT");
        assertThat(registration.path("forcePairing").booleanValue()).isFalse();
        assertThat(registration.path("manifest").path("signed").path("appId").stringValue()).isEqualTo("com.lge.test");
        //the signed part is the text of the open-source clients to the letter, its Cyrillic and Korean names included
        assertThat(registration.path("manifest").path("signed").path("localizedAppNames").path("zxx-XX").stringValue())
            .isEqualTo("ЛГ Rэмotэ AПП");
        assertThat(registration.path("manifest").path("signed").path("localizedAppNames").path("ko-KR").stringValue())
            .isEqualTo("리모컨 앱");
        assertThat(television.received.subList(1, 3)).extracting(message -> message.path("uri").stringValue())
            .containsExactly(TelevisionClient.POWER_STATE, TelevisionClient.FOREGROUND_APP);
        assertThat(levels()).doesNotContain(Level.WARN, Level.INFO);
    }

    //the LG closes the socket on an http(s) Origin before it answers (the first real reading, 2026-12-02): the upgrade
    //goes without one, as the probe of HAS-532 did
    @Test
    void should_upgrade_without_an_origin() throws InterruptedException {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, ACTIVE)
            .answer(TelevisionClient.FOREGROUND_APP, HDMI_2);
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.on("HDMI_2"));

        final RecordedRequest upgrade = server.takeRequest();
        assertThat(upgrade.getHeaders().get("Upgrade")).isEqualToIgnoringCase("websocket");
        assertThat(upgrade.getHeaders().get("Origin")).isNull();
    }

    @Test
    void should_read_on_with_the_application_in_front() {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, ACTIVE)
            .answer(TelevisionClient.FOREGROUND_APP, """
                {"type":"response","id":"%s","payload":{"returnValue":true,"appId":"netflix"}}""");
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.on("netflix"));
    }

    @Test
    void should_read_on_with_the_screen_off() {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, """
                {"type":"response","id":"%s","payload":{"returnValue":true,"state":"Screen Off"}}""")
            .answer(TelevisionClient.FOREGROUND_APP, HDMI_2);
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.on("HDMI_2"));
    }

    //the seconds after turnOff, before the television falls silent: off, the application in front is not asked
    @Test
    void should_read_off_in_active_standby() {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, """
            {"type":"response","id":"%s","payload":{"returnValue":true,"state":"Active Standby"}}""");
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.off());
        assertThat(television.received).hasSize(2);
    }

    //a refused registration, an error, returnValue false, an answer that is not the model, a socket closed after
    //connecting: the television was reached, so the reading failed - a WARN, never "off"
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        register | {"type":"error","id":"%s","error":"401 insufficient permissions"}
        register | {"type":"response","id":"%s","payload":{"pairingType":"PROMPT"}}
        register | close
        power    | {"type":"error","id":"%s","error":"404 no such service or method"}
        power    | {"type":"response","id":"%s","payload":{"returnValue":false}}
        power    | {"type":"response","id":"%s","payload":{"returnValue":true}}
        power    | {"type":"response","id":"%s","payload":{"returnValue":true,"state":7}}
        power    | {"type":"response","id":"%s"}
        power    | not json
        power    | close
        app      | {"type":"response","id":"%s","payload":{"returnValue":true}}
        app      | close
        """)
    void should_fail_a_reading_of_a_television_reached(final String step, final String answer) {
        television.answer(REGISTER, REGISTERED).answer(TelevisionClient.POWER_STATE, ACTIVE)
            .answer(TelevisionClient.FOREGROUND_APP, HDMI_2);
        television.answer(switch (step) {
            case "register" -> REGISTER;
            case "power" -> TelevisionClient.POWER_STATE;
            default -> TelevisionClient.FOREGROUND_APP;
        }, answer);
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.failed());
        assertThat(levels()).containsExactly(Level.WARN);
    }

    //the television answers nothing in standby
    @Test
    void should_read_off_when_the_television_does_not_answer_in_time() {
        upgrade();

        assertThat(read()).isEqualTo(TelevisionReading.off());
        assertThat(levels()).containsExactly(Level.INFO);
    }

    @Test
    void should_read_off_without_a_connection() throws IOException {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        assertThat(read(televisionAt("localhost:" + closedPort, fingerprintOf(CERTIFICATE))))
            .isEqualTo(TelevisionReading.off());
        assertThat(levels()).doesNotContain(Level.WARN, Level.INFO);
    }

    //a socket that takes the connection and never speaks TLS: the WebSocket never opened, so the usual off of a
    //television that cannot be reached - DEBUG, not the INFO of one that fell silent
    @Test
    void should_read_off_quietly_when_the_websocket_never_opens() throws IOException {
        try (ServerSocket silent = new ServerSocket(0)) {
            assertThat(read(televisionAt("localhost:" + silent.getLocalPort(), fingerprintOf(CERTIFICATE))))
                .isEqualTo(TelevisionReading.off());
        }
        assertThat(levels()).doesNotContain(Level.WARN, Level.INFO);
    }

    //a certificate that is not the pinned one is never trusted - a failed reading, not "off"
    @Test
    void should_fail_on_a_certificate_that_is_not_the_pinned_one() {
        upgrade();
        final HeldCertificate another = new HeldCertificate.Builder().commonName("another").build();

        assertThat(read(televisionAt("localhost:" + server.getPort(), fingerprintOf(another))).state())
            .isEqualTo(TelevisionState.FAILED);
        assertThat(levels()).containsExactly(Level.WARN);
    }

    @Test
    void should_fail_when_the_upgrade_is_refused() {
        server.enqueue(new MockResponse.Builder().code(404).build());

        assertThat(read()).isEqualTo(TelevisionReading.failed());
        assertThat(levels()).containsExactly(Level.WARN);
    }

    @Test
    void should_never_put_the_client_key_into_the_television_it_logs() {
        assertThat(televisionAt("192.0.2.1", fingerprintOf(CERTIFICATE)).toString()).doesNotContain(CLIENT_KEY);
    }

    @ParameterizedTest
    @CsvSource({"192.0.2.1, wss://192.0.2.1:3001/", "192.0.2.1:3000, wss://192.0.2.1:3000/", "localhost:1, wss://localhost:1/"})
    void should_reach_the_ssap_port_unless_the_address_names_one(final String address, final String uri) {
        assertThat(TelevisionClient.uriOf(address)).isEqualTo(URI.create(uri));
    }

    @ParameterizedTest
    @CsvSource({"com.webos.app.hdmi1, HDMI_1", "com.webos.app.hdmi2, HDMI_2", "com.webos.app.livetv, com.webos.app.livetv"})
    void should_name_the_input_as_switch_input_names_it(final String appId, final String input) {
        assertThat(TelevisionClient.inputOf(appId)).isEqualTo(input);
    }

    //answers each message by its type (register) or its URI, with the id it was sent; "close" closes the socket and a
    //message without an answer is never answered
    private static final class FakeTelevision extends WebSocketListener {

        private final Map<String, String> answers = new HashMap<>();
        private final List<JsonNode> received = new CopyOnWriteArrayList<>();

        private FakeTelevision answer(final String key, final String answer) {
            answers.put(key, answer);
            return this;
        }

        @Override
        public void onMessage(@NotNull final WebSocket webSocket, @NotNull final String text) {
            final JsonNode message = JSON_MAPPER.readTree(text);
            received.add(message);
            final String type = message.path("type").stringValue();
            final String answer = answers.get(REGISTER.equals(type) ? REGISTER : message.path("uri").stringValue());
            if (CLOSE.equals(answer)) {
                webSocket.close(1000, "bye");
            } else if (answer != null) {
                webSocket.send(answer.formatted(message.path("id").stringValue()));
            }
        }

        //the close of the client is answered, as a television does - the server shuts down without waiting for it
        @Override
        public void onClosing(@NotNull final WebSocket webSocket, final int code, @NotNull final String reason) {
            webSocket.close(code, null);
        }
    }
}

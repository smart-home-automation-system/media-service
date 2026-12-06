package cloud.cholewa.media.television;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-542: one GET of the REST API per reading against a fake Samsung - a MockWebServer answering what the television of
//the sanctum answered on 2026-12-01 (HAS-532). Never the television of the house
class SamsungTelevisionReaderTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(1);
    private static final String DEVICE_INFO = """
        {"device":{"FrameTVSupport":"false","GamePadSupport":"true","PowerState":"%s","TokenAuthSupport":"true",
        "modelName":"QE75Q77DATXXH","networkType":"wired","type":"Samsung SmartTV"},
        "id":"uuid:00000000-0000-0000-0000-000000000000","name":"Samsung Q77DA 75","type":"Samsung SmartTV",
        "version":"2.0.25"}""";

    private final ListAppender<ILoggingEvent> readerLog = new ListAppender<>();
    private MockWebServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        readerLog.start();
        ((Logger) LoggerFactory.getLogger(SamsungTelevisionReader.class)).addAppender(readerLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(SamsungTelevisionReader.class)).detachAppender(readerLog);
        server.close();
    }

    private static Television samsungAt(final String address) {
        return new Television(2, TelevisionVendor.SAMSUNG, RoomName.SANCTUM, address, null, null, null, TIMEOUT);
    }

    private TelevisionReading read() {
        return read(samsungAt("localhost:" + server.getPort()));
    }

    private static TelevisionReading read(final Television television) {
        final SamsungTelevisionReader reader =
            new SamsungTelevisionReader(new TelevisionProperties(List.of(television)), WebClient.builder());
        final TelevisionReading[] reading = new TelevisionReading[1];
        reader.read(television).as(StepVerifier::create)
            .consumeNextWith(next -> reading[0] = next)
            .verifyComplete();
        return reading[0];
    }

    private void answer(final int code, final String body) {
        server.enqueue(new MockResponse.Builder().code(code).addHeader("Content-Type", "application/json")
            .body(body).build());
    }

    private List<Level> levels() {
        return readerLog.list.stream().map(ILoggingEvent::getLevel).toList();
    }

    @Test
    void should_read_on_while_the_picture_is_shown() throws InterruptedException {
        answer(200, DEVICE_INFO.formatted("on"));

        assertThat(read()).isEqualTo(TelevisionReading.on(null));

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(request.getTarget()).isEqualTo("/api/v2/");
        assertThat(levels()).doesNotContain(Level.WARN, Level.INFO);
    }

    @Test
    void should_read_off_in_standby() {
        answer(200, DEVICE_INFO.formatted("standby"));

        assertThat(read()).isEqualTo(TelevisionReading.off());
        assertThat(levels()).doesNotContain(Level.WARN, Level.INFO);
    }

    //the television answered, but not the model: a failed reading told at WARN, never "off"
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "200 | {}",
        "200 | {\"device\":{}}",
        "200 | {\"device\":{\"PowerState\":\"\"}}",
        "200 | {\"device\":{\"PowerState\":true}}",
        "200 | {\"device\":{\"PowerState\":\"suspend\"}}",
        "200 | not json",
        "404 | {\"device\":{\"PowerState\":\"on\"}}",
        "500 | {}"
    })
    void should_fail_a_reading_of_an_answer_that_is_not_the_model(final int code, final String body) {
        answer(code, body);

        assertThat(read()).isEqualTo(TelevisionReading.failed());
        assertThat(levels()).containsExactly(Level.WARN);
    }

    @Test
    void should_fail_a_reading_of_an_answer_without_a_body() {
        server.enqueue(new MockResponse.Builder().code(200).build());

        assertThat(read()).isEqualTo(TelevisionReading.failed());
        assertThat(levels()).containsExactly(Level.WARN);
    }

    //the Samsung answers in standby too (HAS-532): one that is not reached has no power or is off the network - unknown,
    //never "off"; INFO, nothing is wrong with the service
    @Test
    void should_fail_a_reading_without_a_connection() throws IOException {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        assertThat(read(samsungAt("localhost:" + closedPort))).isEqualTo(TelevisionReading.failed());
        assertThat(levels()).containsExactly(Level.INFO);
    }

    //a socket that takes the connection and never answers
    @Test
    void should_fail_a_reading_without_an_answer_in_time() throws IOException {
        try (ServerSocket silent = new ServerSocket(0)) {
            assertThat(read(samsungAt("localhost:" + silent.getLocalPort()))).isEqualTo(TelevisionReading.failed());
        }
        assertThat(levels()).containsExactly(Level.INFO);
    }

    //a television that took the connection and closed it without an answer was reached: WARN, not the INFO of one that
    //could not be reached
    @Test
    void should_fail_a_reading_loudly_when_the_television_closes_the_connection() throws Exception {
        try (ServerSocket closing = new ServerSocket(0)) {
            final Thread acceptor = Thread.ofVirtual().start(() -> closeTheFirstConnection(closing));

            assertThat(read(samsungAt("localhost:" + closing.getLocalPort()))).isEqualTo(TelevisionReading.failed());
            acceptor.join(TIMEOUT);
        }
        assertThat(levels()).containsExactly(Level.WARN);
    }

    private static void closeTheFirstConnection(final ServerSocket server) {
        try (Socket socket = server.accept()) {
            socket.getInputStream().read();
        } catch (IOException e) {
            //the test ended first - nothing to close
        }
    }

    @Test
    void should_fail_a_reading_of_a_television_that_is_not_a_configured_samsung() {
        final Television samsung = samsungAt("localhost:" + server.getPort());
        final Television another = new Television(
            3, TelevisionVendor.SAMSUNG, RoomName.BEDROOM, "localhost:" + server.getPort(), null, null, null, TIMEOUT);
        final SamsungTelevisionReader reader =
            new SamsungTelevisionReader(new TelevisionProperties(List.of(samsung)), WebClient.builder());

        reader.read(another).as(StepVerifier::create)
            .expectNext(TelevisionReading.failed())
            .verifyComplete();
        assertThat(levels()).containsExactly(Level.WARN);
        assertThat(server.getRequestCount()).isZero();
    }

    @Test
    void should_read_again_on_every_subscription() {
        answer(200, DEVICE_INFO.formatted("on"));
        answer(200, DEVICE_INFO.formatted("standby"));
        final Television samsung = samsungAt("localhost:" + server.getPort());
        final SamsungTelevisionReader reader =
            new SamsungTelevisionReader(new TelevisionProperties(List.of(samsung)), WebClient.builder());
        final Mono<TelevisionReading> reading = reader.read(samsung);

        reading.as(StepVerifier::create).expectNext(TelevisionReading.on(null)).verifyComplete();
        reading.as(StepVerifier::create).expectNext(TelevisionReading.off()).verifyComplete();
    }

    @Test
    void should_read_only_samsung_televisions() {
        assertThat(new SamsungTelevisionReader(
            new TelevisionProperties(List.of(samsungAt("localhost:1"))), WebClient.builder()).vendor())
            .isEqualTo(TelevisionVendor.SAMSUNG);
    }

    @ParameterizedTest
    @CsvSource({
        "192.0.2.16, http://192.0.2.16:8001",
        "192.0.2.16:8002, http://192.0.2.16:8002",
        "samsung.invalid, http://samsung.invalid:8001"
    })
    void should_reach_the_rest_port_unless_the_address_names_one(final String address, final String uri) {
        assertThat(SamsungTelevisionReader.uriOf(address)).isEqualTo(URI.create(uri));
    }
}

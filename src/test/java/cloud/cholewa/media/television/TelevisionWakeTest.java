package cloud.cholewa.media.television;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.media.error.TelevisionError;
import cloud.cholewa.media.error.TelevisionException;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.net.ServerSocket;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-537: the wake through amx-service - once, 202 is the master taking it, anything else WAKE_FAILED with a WARN
class TelevisionWakeTest {

    private final ListAppender<ILoggingEvent> wakeLog = new ListAppender<>();
    private MockWebServer server;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        wakeLog.start();
        ((Logger) LoggerFactory.getLogger(TelevisionWake.class)).addAppender(wakeLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(TelevisionWake.class)).detachAppender(wakeLog);
        server.close();
    }

    private static TelevisionWake wakeAt(final int port) {
        return new TelevisionWake(WebClient.builder().baseUrl("http://localhost:" + port).build());
    }

    @Test
    void should_wake_through_amx_service() throws InterruptedException {
        server.enqueue(new MockResponse.Builder().code(202)
            .addHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .body("{\"sentAt\":\"2026-12-03T18:00:00\"}").build());

        wakeAt(server.getPort()).wake().as(StepVerifier::create).verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("POST");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/home/amx/television/wake");
        assertThat(server.getRequestCount()).isEqualTo(1);
        assertThat(wakeLog.list).isEmpty();
    }

    //what amx-service said is a WARN, never passed on; the wake is never sent again
    @Test
    void should_fail_when_amx_service_refuses() {
        server.enqueue(new MockResponse.Builder().code(502)
            .addHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .body("{\"errors\":[{\"code\":\"FRAME_REFUSED\",\"message\":\"Frame refused\"}]}").build());

        wakeAt(server.getPort()).wake().as(StepVerifier::create)
            .expectErrorSatisfies(e -> assertThat(e)
                .isInstanceOfSatisfying(TelevisionException.WakeFailed.class,
                    failed -> assertThat(failed.getError()).isEqualTo(TelevisionError.WAKE_FAILED))
                .hasMessage("amx-service answered 502"))
            .verify();

        assertThat(server.getRequestCount()).isEqualTo(1);
        assertThat(wakeLog.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("502").contains("FRAME_REFUSED");
        });
    }

    @Test
    void should_fail_when_amx_service_cannot_be_reached() throws IOException {
        final int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }

        wakeAt(closedPort).wake().as(StepVerifier::create)
            .expectError(TelevisionException.WakeFailed.class)
            .verify();

        assertThat(wakeLog.list).singleElement().extracting(ILoggingEvent::getLevel).isEqualTo(Level.WARN);
    }
}

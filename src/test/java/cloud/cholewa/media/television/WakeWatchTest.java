package cloud.cholewa.media.television;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import cloud.cholewa.home.model.RoomName;
import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-537: a wake confirmed by the next readings - an INFO when the television is on, a WARN once the bound passed
class WakeWatchTest {

    private static final LocalDateTime WOKEN_AT = LocalDateTime.of(2026, 12, 3, 18, 0, 0);
    private static final Television LG = new Television(
        1, TelevisionVendor.LG, RoomName.BEDROOM, "localhost:1", "00".repeat(32), "key", Duration.ofSeconds(5));

    private final WakeWatch sut = new WakeWatch();
    private final ListAppender<ILoggingEvent> watchLog = new ListAppender<>();

    @BeforeEach
    void setUp() {
        watchLog.start();
        ((Logger) LoggerFactory.getLogger(WakeWatch.class)).addAppender(watchLog);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(WakeWatch.class)).detachAppender(watchLog);
    }

    @Test
    void should_tell_the_television_came_up_after_the_wake() {
        sut.woken(LG, WOKEN_AT);

        sut.read(LG, TelevisionReading.off(), WOKEN_AT.plusSeconds(10));
        sut.read(LG, TelevisionReading.on("HDMI_2"), WOKEN_AT.plusSeconds(40));
        sut.read(LG, TelevisionReading.on("HDMI_2"), WOKEN_AT.plusSeconds(70));

        assertThat(watchLog.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("40 s after the wake");
        });
    }

    //off readings past the bound: one WARN, and the wake is no longer waited for
    @Test
    void should_warn_once_when_the_television_did_not_come_up_within_the_bound() {
        sut.woken(LG, WOKEN_AT);

        sut.read(LG, TelevisionReading.off(), WOKEN_AT.plus(WakeWatch.WAKE_BOUND));
        sut.read(LG, TelevisionReading.failed(), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(1));
        sut.read(LG, TelevisionReading.off(), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(30));
        sut.read(LG, TelevisionReading.on("HDMI_2"), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(60));

        assertThat(watchLog.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("did not come up within PT2M");
        });
    }

    //a failed reading past the bound is no verdict: the wait goes on, and the television on later is told
    @Test
    void should_keep_waiting_through_a_failed_reading_past_the_bound() {
        sut.woken(LG, WOKEN_AT);

        sut.read(LG, TelevisionReading.failed(), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(10));
        sut.read(LG, TelevisionReading.on("HDMI_2"), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(40));

        assertThat(watchLog.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("160 s after the wake");
        });
    }

    @Test
    void should_say_nothing_of_a_television_not_woken() {
        sut.read(LG, TelevisionReading.on("HDMI_2"), WOKEN_AT);
        sut.read(LG, TelevisionReading.off(), WOKEN_AT.plusMinutes(10));

        assertThat(watchLog.list).isEmpty();
    }

    //a second wake starts the wait again
    @Test
    void should_wait_again_after_a_second_wake() {
        sut.woken(LG, WOKEN_AT);
        sut.woken(LG, WOKEN_AT.plusSeconds(90));

        sut.read(LG, TelevisionReading.off(), WOKEN_AT.plus(WakeWatch.WAKE_BOUND).plusSeconds(1));

        assertThat(watchLog.list).isEmpty();
    }
}

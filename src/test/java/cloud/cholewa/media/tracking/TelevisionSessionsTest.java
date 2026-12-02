package cloud.cholewa.media.tracking;

import cloud.cholewa.media.tracking.SessionWrite.End;
import cloud.cholewa.media.tracking.SessionWrite.Seen;
import cloud.cholewa.media.tracking.SessionWrite.Start;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

//HAS-534: what a reading that answered does to the sessions of a television - without a database
class TelevisionSessionsTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 2, 18, 30, 0);
    private static final OpenSession OPEN = new OpenSession(7, AT.minusSeconds(30));

    @Test
    void should_start_a_session_when_on_without_one() {
        assertThat(TelevisionSessions.withoutSession(1, true, AT)).containsExactly(new Start(1, AT));
    }

    @Test
    void should_do_nothing_when_off_without_a_session() {
        assertThat(TelevisionSessions.withoutSession(1, false, AT)).isEmpty();
    }

    @Test
    void should_move_the_last_sight_when_on_again() {
        assertThat(TelevisionSessions.withSession(1, OPEN, true, AT)).containsExactly(new Seen(7, AT));
    }

    //the reading that saw the television off ends the session
    @Test
    void should_end_the_session_at_the_reading_that_saw_it_off() {
        assertThat(TelevisionSessions.withSession(1, OPEN, false, AT)).containsExactly(new End(7, AT));
    }

    //exactly 5 minutes is no gap yet - the session goes on
    @Test
    void should_keep_the_session_after_a_gap_of_exactly_five_minutes() {
        final OpenSession open = new OpenSession(7, AT.minusMinutes(5));

        assertThat(TelevisionSessions.withSession(1, open, true, AT)).containsExactly(new Seen(7, AT));
        assertThat(TelevisionSessions.withSession(1, open, false, AT)).containsExactly(new End(7, AT));
    }

    //a gap of more than 5 minutes: what happened in between is not known, so the session ends at its last sight and a
    //television still on starts a new one
    @Test
    void should_end_the_session_at_its_last_sight_after_a_longer_gap_and_start_a_new_one() {
        final OpenSession open = new OpenSession(7, AT.minusMinutes(5).minusSeconds(1));

        assertThat(TelevisionSessions.withSession(1, open, true, AT))
            .containsExactly(new End(7, open.lastSeenAt()), new Start(1, AT));
    }

    @Test
    void should_end_the_session_at_its_last_sight_when_off_after_a_longer_gap() {
        final OpenSession open = new OpenSession(7, AT.minusMinutes(42));

        assertThat(TelevisionSessions.withSession(1, open, false, AT)).containsExactly(new End(7, open.lastSeenAt()));
    }
}

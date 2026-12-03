package cloud.cholewa.media.error;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

//The names of the causes are the codes of the answers to a read of the treadmill (HAS-540) and to a switch of its
//television rule (HAS-538) - wire contract for the
//dashboard: renaming one is a breaking change, made together with the dashboard
class TreadmillErrorTest {

    @Test
    void should_keep_the_names_of_the_codes() {
        assertThat(Arrays.stream(TreadmillError.values()).map(Enum::name))
            .containsExactly("INVALID_PERIOD", "INVALID_AUTOMATION");
    }
}

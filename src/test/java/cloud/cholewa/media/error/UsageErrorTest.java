package cloud.cholewa.media.error;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

//The names of the causes are the codes of the answers to a usage read of the treadmill (HAS-540) and of a television
//(HAS-535) - wire contract for the dashboard: renaming one is a breaking change, made together with the dashboard
class UsageErrorTest {

    @Test
    void should_keep_the_names_of_the_codes() {
        assertThat(Arrays.stream(UsageError.values()).map(Enum::name))
            .containsExactly("INVALID_PERIOD");
    }
}

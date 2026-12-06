package cloud.cholewa.media.error;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

//The names of the causes are the codes of the answers to a command to a television (HAS-537) - wire contract for the
//dashboard, which words each of them: renaming one is a breaking change, made together with the dashboard
class TelevisionErrorTest {

    @Test
    void should_keep_the_names_of_the_codes() {
        assertThat(Arrays.stream(TelevisionError.values()).map(Enum::name)).containsExactly(
            "UNKNOWN_TELEVISION", "TELEVISION_COMMAND_NOT_SUPPORTED", "TELEVISION_UNAVAILABLE", "TELEVISION_REFUSED",
            "TELEVISION_PAIRING_LOST", "TELEVISION_TIMEOUT", "WAKE_FAILED");
    }
}

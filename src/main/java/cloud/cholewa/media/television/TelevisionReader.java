package cloud.cholewa.media.television;

import cloud.cholewa.media.config.TelevisionProperties.Television;
import cloud.cholewa.media.config.TelevisionProperties.TelevisionVendor;
import reactor.core.publisher.Mono;

/**
 * Reads whether a television is on (HAS-533) - implemented by the client of each vendor (LG now, the Samsung of HAS-542
 * later).
 */
public interface TelevisionReader {

    //the vendor whose televisions this reader reads
    TelevisionVendor vendor();

    //one reading of the television; emits exactly one reading and never errors - a failure is a FAILED reading
    Mono<TelevisionReading> read(Television television);
}

package cloud.cholewa.media.television;

//What makes an SSAP session of an LG fail after the connection was made - a failed reading, never "off" (HAS-533)
abstract sealed class SsapException extends RuntimeException {

    SsapException(final String message) {
        super(message);
    }

    //the television answered, but refused: the registration, a request answered with an error or returnValue false
    static final class Refused extends SsapException {
        Refused(final String message) {
            super(message);
        }
    }

    //the socket closed before the answer came
    static final class Closed extends SsapException {
        Closed(final String message) {
            super(message);
        }
    }

    //the answer is not the model: not JSON, or a field the reading needs is missing
    static final class Malformed extends SsapException {
        Malformed(final String message) {
            super(message);
        }
    }
}

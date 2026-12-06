package cloud.cholewa.media.error;

import lombok.Getter;

//A command to a television the API refuses, by its cause (HAS-537, HAS-578); one subclass per cause, so each has its own
//DomainExceptionProcessor of cholewa-commons with its status (ExceptionHandlerConfig). The message is answered as details
//for a 4xx only - never what the television or amx-service said
@Getter
public abstract class TelevisionException extends RuntimeException {

    private final TelevisionError error;

    protected TelevisionException(final TelevisionError error, final String message) {
        super(message);
        this.error = error;
    }

    public static final class UnknownTelevision extends TelevisionException {
        public UnknownTelevision(final int id) {
            super(TelevisionError.UNKNOWN_TELEVISION, "No television has the id " + id);
        }
    }

    public static final class CommandNotSupported extends TelevisionException {
        public CommandNotSupported(final String television) {
            super(TelevisionError.TELEVISION_COMMAND_NOT_SUPPORTED, "The " + television + " television does not take this command");
        }
    }

    public static final class Unavailable extends TelevisionException {
        public Unavailable(final String reason) {
            super(TelevisionError.TELEVISION_UNAVAILABLE, reason);
        }
    }

    public static final class Refused extends TelevisionException {
        public Refused(final String reason) {
            super(TelevisionError.TELEVISION_REFUSED, reason);
        }
    }

    public static final class PairingLost extends TelevisionException {
        public PairingLost(final String reason) {
            super(TelevisionError.TELEVISION_PAIRING_LOST, reason);
        }
    }

    public static final class Timeout extends TelevisionException {
        public Timeout(final String reason) {
            super(TelevisionError.TELEVISION_TIMEOUT, reason);
        }
    }

    public static final class WakeFailed extends TelevisionException {
        public WakeFailed(final String reason) {
            super(TelevisionError.WAKE_FAILED, reason);
        }
    }
}

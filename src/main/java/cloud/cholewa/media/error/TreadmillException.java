package cloud.cholewa.media.error;

import lombok.Getter;

//A read of the treadmill (HAS-540) or a switch of its television rule (HAS-538) the API refuses, by its cause; one subclass per cause, each with its own
//DomainExceptionProcessor of cholewa-commons (ExceptionHandlerConfig). The message is answered as details of the 400
@Getter
public abstract class TreadmillException extends RuntimeException {

    private final TreadmillError error;

    protected TreadmillException(final TreadmillError error, final String message) {
        super(message);
        this.error = error;
    }

    public static final class InvalidPeriod extends TreadmillException {
        public InvalidPeriod(final String reason) {
            super(TreadmillError.INVALID_PERIOD, reason);
        }
    }

    public static final class InvalidAutomation extends TreadmillException {
        public InvalidAutomation(final String reason) {
            super(TreadmillError.INVALID_AUTOMATION, reason);
        }
    }
}

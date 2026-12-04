package cloud.cholewa.media.error;

import lombok.Getter;

//A switch of the television rule of the treadmill (HAS-538) the API refuses, by its cause; one subclass per cause, each
//with its own DomainExceptionProcessor of cholewa-commons (ExceptionHandlerConfig). The message is answered as details of
//the 400. A refused period of its reads is InvalidPeriodException
@Getter
public abstract class TreadmillException extends RuntimeException {

    private final TreadmillError error;

    protected TreadmillException(final TreadmillError error, final String message) {
        super(message);
        this.error = error;
    }

    public static final class InvalidAutomation extends TreadmillException {
        public InvalidAutomation(final String reason) {
            super(TreadmillError.INVALID_AUTOMATION, reason);
        }
    }
}

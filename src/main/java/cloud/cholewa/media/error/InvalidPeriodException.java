package cloud.cholewa.media.error;

//A usage read - of the treadmill (HAS-540) or of a television (HAS-535) - over a period the API refuses: from after to,
//or more days than a read may take. Its own DomainExceptionProcessor of cholewa-commons (ExceptionHandlerConfig), 400
//INVALID_PERIOD; the message is answered as details
public final class InvalidPeriodException extends RuntimeException {

    public InvalidPeriodException(final String reason) {
        super(reason);
    }
}

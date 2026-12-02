package cloud.cholewa.media.television;

/**
 * One reading of a television (HAS-533): on with the input on its screen, off, or failed. {@code input} is set only when
 * the television is on and answered it - the HDMI input as the television names it ({@code HDMI_2}), otherwise the id of
 * the application in front.
 */
public record TelevisionReading(TelevisionState state, String input) {

    public static TelevisionReading on(final String input) {
        return new TelevisionReading(TelevisionState.ON, input);
    }

    public static TelevisionReading off() {
        return new TelevisionReading(TelevisionState.OFF, null);
    }

    public static TelevisionReading failed() {
        return new TelevisionReading(TelevisionState.FAILED, null);
    }

    /**
     * {@code OFF} - no connection, or no answer in time: the television answers nothing in standby. {@code FAILED} - it
     * was reached but the reading could not be made (a refused registration, a socket closed after connecting, an answer
     * that is not the model, a certificate that is not the pinned one) - never read as off.
     */
    public enum TelevisionState {
        ON, OFF, FAILED
    }
}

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
     * {@code OFF} - an LG not reached, or not answering in time: it answers nothing in standby; a Samsung answering
     * {@code standby}. {@code FAILED} - the reading could not be made: an LG reached that could not be read (a refused
     * registration, a socket closed after connecting, an answer that is not the model, a certificate that is not the
     * pinned one), a Samsung that answered something else than the model or did not answer at all (it answers in
     * standby too, so silence is not off - HAS-532). Never read as off.
     */
    public enum TelevisionState {
        ON, OFF, FAILED
    }
}

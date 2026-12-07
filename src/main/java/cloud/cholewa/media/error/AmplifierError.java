package cloud.cholewa.media.error;

import cloud.cholewa.commons.error.model.ErrorId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

//The causes of an unlock (HAS-515) or a power command of an amplifier (HAS-579) the API refuses. Their names are the codes
//of the answer (ErrorId.codeOf) - wire contract for the dashboard, which words each of them (HAS-517, HAS-580); pinned by
//AmplifierErrorTest
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum AmplifierError implements ErrorId {

    //the amplifier answered, but not as one that carried the call out: an unlock not answered with the redirect to the
    //page of an invalid file or to the start page, or the connection of a power command closed before the answer
    AMPLIFIER_REFUSED("Amplifier refused"),

    //no connection to the amplifier - nothing was sent
    AMPLIFIER_UNAVAILABLE("Amplifier unavailable"),

    //no answer within the timeout of the amplifier - the file may have been taken, or the command carried out, all the
    //same
    AMPLIFIER_TIMEOUT("Amplifier timeout"),

    //another unlock is on its way to the amplifier
    UNLOCK_IN_PROGRESS("Unlock in progress"),

    //the member who pressed the button is no switched-on member of the household registry
    UNKNOWN_MEMBER("Unknown household member"),

    //the household profiles could not be read, so the member cannot be checked
    REGISTRY_UNAVAILABLE("Registry unavailable"),

    //no amplifier of media.amplifiers[] has this id (HAS-579)
    UNKNOWN_AMPLIFIER("Unknown amplifier");

    private final String description;
}

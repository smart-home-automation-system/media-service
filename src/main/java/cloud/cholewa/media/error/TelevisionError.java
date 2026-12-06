package cloud.cholewa.media.error;

import cloud.cholewa.commons.error.model.ErrorId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

//The causes of a command to a television the API refuses (HAS-537, the Samsung HAS-578). Their names are the codes of the answer
//(ErrorId.codeOf) - wire contract for the dashboard, which words each of them; pinned by TelevisionErrorTest. The member
//who presses is refused with the codes of the unlock (UNKNOWN_MEMBER, REGISTRY_UNAVAILABLE of AmplifierError)
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum TelevisionError implements ErrorId {

    //no television of media.televisions[] has this id
    UNKNOWN_TELEVISION("Unknown television"),

    //the television does not take this command - the input of the Samsung (IP Control has no input switch, HAS-578)
    TELEVISION_COMMAND_NOT_SUPPORTED("Television command not supported"),

    //no connection to the television - nothing was sent; an LG in standby answers nothing, a Samsung without power neither
    TELEVISION_UNAVAILABLE("Television unavailable"),

    //the television was reached but did not carry the command out: the registration or the command refused, the socket
    //closed before the answer, an answer that is not the model, a certificate that is not the pinned one
    TELEVISION_REFUSED("Television refused"),

    //the Samsung refused the token of its IP Control pairing (-32700 - a wrong or revoked token, HAS-578): it has to be
    //paired again and the secret replaced
    TELEVISION_PAIRING_LOST("Television pairing lost"),

    //the television was reached and did not answer in time - the command may have been carried out
    TELEVISION_TIMEOUT("Television timeout"),

    //the wake did not go out: amx-service not reached, or it did not answer 202 (its frame server not connected, the
    //master refused the line, no answer in time - the wake may have been sent)
    WAKE_FAILED("Wake failed");

    private final String description;
}

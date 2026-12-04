package cloud.cholewa.media.error;

import cloud.cholewa.commons.error.model.ErrorId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

//The causes of a switch of the television rule of the treadmill (HAS-538) the API refuses. Their names are the codes of
//the answer (ErrorId.codeOf) - wire contract for the dashboard; pinned by TreadmillErrorTest. A refused period of its
//reads is UsageError.INVALID_PERIOD (HAS-535 moved it there, the code answered unchanged)
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum TreadmillError implements ErrorId {

    //the switch of the television rule without enabled (HAS-538)
    INVALID_AUTOMATION("Invalid automation");

    private final String description;
}

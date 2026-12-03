package cloud.cholewa.media.error;

import cloud.cholewa.commons.error.model.ErrorId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

//The causes of a read of the treadmill (HAS-540) or a switch of its television rule (HAS-538) the API refuses. Their names are the codes of the answer
//(ErrorId.codeOf) - wire contract for the dashboard; pinned by TreadmillErrorTest
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum TreadmillError implements ErrorId {

    //from after to, or more days than a read may take
    INVALID_PERIOD("Invalid period"),
    //the switch of the television rule without enabled (HAS-538)
    INVALID_AUTOMATION("Invalid automation");

    private final String description;
}

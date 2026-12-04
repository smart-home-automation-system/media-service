package cloud.cholewa.media.error;

import cloud.cholewa.commons.error.model.ErrorId;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

//The causes of a usage read - of the treadmill (HAS-540) or of a television (HAS-535) - the API refuses. Their names are
//the codes of the answer (ErrorId.codeOf) - wire contract for the dashboard; pinned by UsageErrorTest. INVALID_PERIOD was
//a constant of TreadmillError until HAS-535 - the code answered is the same
@Getter
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public enum UsageError implements ErrorId {

    //from after to, or more days than a read may take
    INVALID_PERIOD("Invalid period");

    private final String description;
}

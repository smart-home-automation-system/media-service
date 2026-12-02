package cloud.cholewa.media.television;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

//A message of SSAP, the WebSocket protocol of an LG webOS television: sent with a type (register, request), an id the
//television echoes, the URI of a request and its payload; answered with a type (registered, response, error), the id,
//the payload and the text of an error
@JsonInclude(JsonInclude.Include.NON_NULL)
record SsapMessage(String type, String id, String uri, JsonNode payload, String error) {

    static final String REGISTER = "register";
    static final String REGISTERED = "registered";
    static final String REQUEST = "request";
    static final String RESPONSE = "response";
}

package cloud.cholewa.media.television;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

//The commands to a television (HAS-537, the Samsung HAS-578) by its id in media.televisions[] - writes to the house by a
//member of the household, from the dashboard. 202 once the television carried the command out, or for on of the LG once
//the Television master took the wake (the television comes up some seconds later - the readings tell); 400
//UNKNOWN_MEMBER, 404 UNKNOWN_TELEVISION, 409 TELEVISION_COMMAND_NOT_SUPPORTED (the input of the Samsung), 502
//TELEVISION_REFUSED / TELEVISION_PAIRING_LOST / WAKE_FAILED, 503 TELEVISION_UNAVAILABLE / REGISTRY_UNAVAILABLE, 504
//TELEVISION_TIMEOUT (it may have been carried out)
@RestController
@RequestMapping("/televisions")
@RequiredArgsConstructor
public class TelevisionController {

    private static final String ON = "on";

    private final TelevisionCommandService commandService;

    @PostMapping("/{id}/power")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<Void> power(
        @PathVariable @Positive final int id,
        @RequestParam @Pattern(regexp = "on|off", message = "state must be on or off") final String state,
        @RequestParam @Pattern(regexp = "dashboard", message = "source must be dashboard") final String source,
        @RequestParam @NotBlank @Size(max = 50) final String member
    ) {
        return commandService.power(id, ON.equals(state), source, member);
    }

    //the input as the television names it: HDMI_1, HDMI_2 (the treadmill), AV_1, COMP_1 on the LG of the bedroom
    @PostMapping("/{id}/input")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<Void> input(
        @PathVariable @Positive final int id,
        @RequestParam @Pattern(regexp = "[A-Z]{2,8}_\\d{1,2}", message = "input must be an input such as HDMI_2")
        final String input,
        @RequestParam @Pattern(regexp = "dashboard", message = "source must be dashboard") final String source,
        @RequestParam @NotBlank @Size(max = 50) final String member
    ) {
        return commandService.input(id, input, source, member);
    }
}

package cloud.cholewa.media.amplifier;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

//The amplifiers that are switched on and off (HAS-579), by their id in media.amplifiers[] - the Denon receiver; the unlock
//of the Harman Kardon stays POST /amplifier/unlock. GET /amplifiers reads each one when asked (its state left out when
//not known, never off). POST /amplifiers/{id}/power is a write to the house by a member of the household, from the
//dashboard: 202 once the amplifier answered the state it was sent; 400 UNKNOWN_MEMBER, 404 UNKNOWN_AMPLIFIER, 502
//AMPLIFIER_REFUSED, 503 AMPLIFIER_UNAVAILABLE / REGISTRY_UNAVAILABLE, 504 AMPLIFIER_TIMEOUT (it may have been carried out)
@RestController
@RequestMapping("/amplifiers")
@RequiredArgsConstructor
public class AmplifiersController {

    private static final String ON = "on";

    private final AmplifierPowerService powerService;

    @GetMapping
    public Flux<AmplifierResponse> amplifiers() {
        return powerService.amplifiers();
    }

    @PostMapping("/{id}/power")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<Void> power(
        @PathVariable @Positive final int id,
        @RequestParam @Pattern(regexp = "on|off", message = "state must be on or off") final String state,
        @RequestParam @Pattern(regexp = "dashboard", message = "source must be dashboard") final String source,
        @RequestParam @NotBlank @Size(max = 50) final String member
    ) {
        return powerService.power(id, ON.equals(state), source, member);
    }
}

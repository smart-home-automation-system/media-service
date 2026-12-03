package cloud.cholewa.media.treadmill;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

//The treadmill of the bedroom (HAS-540): its status, its sessions and its days, and the switch of its television rule
//(HAS-538). The days are dates of the
//house (yyyy-MM-dd), from and to both included, at most 92 days - 400 INVALID_PERIOD otherwise
@RestController
@RequestMapping("/treadmill")
@RequiredArgsConstructor
public class TreadmillController {

    private final TreadmillService treadmillService;

    @GetMapping
    public Mono<TreadmillStatusResponse> status() {
        return treadmillService.status();
    }

    @GetMapping("/sessions")
    public Flux<TreadmillSessionResponse> sessions(
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate from,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate to
    ) {
        return treadmillService.sessions(from, to);
    }

    //the switch of the television rule (HAS-538), {"enabled": true|false} - 400 INVALID_AUTOMATION without it; answers
    //the rule as it stands after the switch
    @PutMapping("/automation")
    public Mono<TreadmillRuleResponse> automation(
        @RequestBody(required = false) final TreadmillAutomationRequest request
    ) {
        return treadmillService.automation(request);
    }

    @GetMapping("/days")
    public Flux<TreadmillDayResponse> days(
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate from,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate to
    ) {
        return treadmillService.days(from, to);
    }
}

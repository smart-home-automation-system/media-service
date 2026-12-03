package cloud.cholewa.media.treadmill;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.LocalDate;

//The treadmill of the bedroom (HAS-540), read only: its status, its sessions and its days. The days are dates of the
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

    @GetMapping("/days")
    public Flux<TreadmillDayResponse> days(
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate from,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate to
    ) {
        return treadmillService.days(from, to);
    }
}

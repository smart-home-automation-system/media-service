package cloud.cholewa.media.tracking;

import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.LocalDate;

//The usage reads of the televisions (HAS-535) for the television cards of the dashboard: the state of every television
//with its time today, and the sessions and the days of one by its id in media.televisions[] - 404 UNKNOWN_TELEVISION.
//The days are dates of the house (yyyy-MM-dd), from and to both included, at most 92 days - 400 INVALID_PERIOD otherwise.
//The commands are TelevisionController (HAS-537)
@RestController
@RequestMapping("/televisions")
@RequiredArgsConstructor
public class TelevisionUsageController {

    private final TelevisionUsageService usageService;

    @GetMapping
    public Flux<TelevisionResponse> televisions() {
        return usageService.televisions();
    }

    @GetMapping("/{id}/sessions")
    public Flux<TelevisionSessionResponse> sessions(
        @PathVariable @Positive final int id,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate from,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate to
    ) {
        return usageService.sessions(id, from, to);
    }

    @GetMapping("/{id}/days")
    public Flux<TelevisionDayResponse> days(
        @PathVariable @Positive final int id,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate from,
        @RequestParam @DateTimeFormat(iso = ISO.DATE) final LocalDate to
    ) {
        return usageService.days(id, from, to);
    }
}

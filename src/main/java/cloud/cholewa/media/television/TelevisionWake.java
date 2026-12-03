package cloud.cholewa.media.television;

import cloud.cholewa.commons.error.DownstreamErrors;
import cloud.cholewa.media.error.TelevisionException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

//The wake of the LG television at the treadmill (HAS-537): POST /home/amx/television/wake of amx-service over k8s DNS,
//which hands the line wol to the frame server of the Television master; the master, in the subnet of the television,
//broadcasts a burst of 10 magic packets 1 s apart - a packet from the cluster cannot wake a sleeping television, and one
//packet does not wake it reliably (HAS-532). Completes when amx-service answered - the master took the line, which says
//nothing of the television: the wake is confirmed by the next readings (WakeWatch). Sent once, never retried; anything
//else is WAKE_FAILED, what amx-service said in the log only
@Slf4j
@Component
public class TelevisionWake {

    static final String WAKE = "/home/amx/television/wake";

    private final WebClient amxServiceWebClient;

    public TelevisionWake(@Qualifier("amxServiceWebClient") final WebClient amxServiceWebClient) {
        this.amxServiceWebClient = amxServiceWebClient;
    }

    public Mono<Void> wake() {
        return amxServiceWebClient.post()
            .uri(WAKE)
            .retrieve()
            .onStatus(HttpStatusCode::isError, response -> DownstreamErrors.read(response)
                .map(error -> {
                    log.warn("amx-service answered {} to the wake of the television: {}", error.status().value(),
                        error.errors());
                    return new TelevisionException.WakeFailed("amx-service answered " + error.status().value());
                }))
            .toBodilessEntity()
            .onErrorMap(failure -> !(failure instanceof TelevisionException), TelevisionWake::notWoken)
            .then();
    }

    //no connection, or no answer in time - then the wake may have been sent all the same
    private static TelevisionException notWoken(final Throwable failure) {
        log.warn("The wake of the television did not reach amx-service or got no answer (it may have been sent): {}",
            failure.toString());
        return new TelevisionException.WakeFailed("amx-service could not be reached or did not answer");
    }
}

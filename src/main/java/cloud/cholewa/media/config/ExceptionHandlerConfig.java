package cloud.cholewa.media.config;

import cloud.cholewa.commons.error.GlobalErrorExceptionHandler;
import cloud.cholewa.commons.error.processor.DomainExceptionProcessor;
import cloud.cholewa.media.error.AmplifierError;
import cloud.cholewa.media.error.AmplifierException;
import cloud.cholewa.media.error.TelevisionError;
import cloud.cholewa.media.error.TelevisionException;
import cloud.cholewa.media.error.InvalidPeriodException;
import cloud.cholewa.media.error.TreadmillError;
import cloud.cholewa.media.error.TreadmillException;
import cloud.cholewa.media.error.UsageError;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.boot.webflux.error.ErrorAttributes;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.codec.ServerCodecConfigurer;

import java.util.Map;

import static java.util.Map.entry;
import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.GATEWAY_TIMEOUT;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

//The error contract of the organization (cholewa-commons) with one processor per cause of a refused unlock (HAS-515) or
//power command of an amplifier (HAS-579) and of a refused command to a television (HAS-537), a refused read of the treadmill (HAS-540) and a refused switch of its
//television rule (HAS-538)
@Configuration
public class ExceptionHandlerConfig {

    @Bean
    @Order(-2)
    public GlobalErrorExceptionHandler globalErrorExceptionHandler(
        final ErrorAttributes errorAttributes,
        final WebProperties webProperties,
        final ApplicationContext applicationContext,
        final ServerCodecConfigurer serverCodecConfigurer
    ) {
        return new GlobalErrorExceptionHandler(
            errorAttributes, webProperties.getResources(), applicationContext, serverCodecConfigurer
        ).withCustomErrorProcessor(Map.ofEntries(
            entry(AmplifierException.Refused.class,
                new DomainExceptionProcessor(BAD_GATEWAY, AmplifierError.AMPLIFIER_REFUSED)),
            entry(AmplifierException.Unavailable.class,
                new DomainExceptionProcessor(SERVICE_UNAVAILABLE, AmplifierError.AMPLIFIER_UNAVAILABLE)),
            entry(AmplifierException.Timeout.class,
                new DomainExceptionProcessor(GATEWAY_TIMEOUT, AmplifierError.AMPLIFIER_TIMEOUT)),
            entry(AmplifierException.InProgress.class,
                new DomainExceptionProcessor(CONFLICT, AmplifierError.UNLOCK_IN_PROGRESS)),
            entry(AmplifierException.UnknownMember.class,
                new DomainExceptionProcessor(BAD_REQUEST, AmplifierError.UNKNOWN_MEMBER)),
            entry(AmplifierException.RegistryUnavailable.class,
                new DomainExceptionProcessor(SERVICE_UNAVAILABLE, AmplifierError.REGISTRY_UNAVAILABLE)),
            entry(AmplifierException.UnknownAmplifier.class,
                new DomainExceptionProcessor(NOT_FOUND, AmplifierError.UNKNOWN_AMPLIFIER)),
            entry(TelevisionException.UnknownTelevision.class,
                new DomainExceptionProcessor(NOT_FOUND, TelevisionError.UNKNOWN_TELEVISION)),
            entry(TelevisionException.CommandNotSupported.class,
                new DomainExceptionProcessor(CONFLICT, TelevisionError.TELEVISION_COMMAND_NOT_SUPPORTED)),
            entry(TelevisionException.Unavailable.class,
                new DomainExceptionProcessor(SERVICE_UNAVAILABLE, TelevisionError.TELEVISION_UNAVAILABLE)),
            entry(TelevisionException.Refused.class,
                new DomainExceptionProcessor(BAD_GATEWAY, TelevisionError.TELEVISION_REFUSED)),
            entry(TelevisionException.PairingLost.class,
                new DomainExceptionProcessor(BAD_GATEWAY, TelevisionError.TELEVISION_PAIRING_LOST)),
            entry(TelevisionException.Timeout.class,
                new DomainExceptionProcessor(GATEWAY_TIMEOUT, TelevisionError.TELEVISION_TIMEOUT)),
            entry(TelevisionException.WakeFailed.class,
                new DomainExceptionProcessor(BAD_GATEWAY, TelevisionError.WAKE_FAILED)),
            entry(InvalidPeriodException.class,
                new DomainExceptionProcessor(BAD_REQUEST, UsageError.INVALID_PERIOD)),
            entry(TreadmillException.InvalidAutomation.class,
                new DomainExceptionProcessor(BAD_REQUEST, TreadmillError.INVALID_AUTOMATION))
        ));
    }
}

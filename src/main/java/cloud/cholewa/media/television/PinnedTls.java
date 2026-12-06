package cloud.cholewa.media.television;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslHandler;
import io.netty.handler.ssl.util.FingerprintTrustManagerFactory;
import reactor.netty.http.client.HttpClient;

import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import java.time.Duration;

//TLS to a television with a self-signed certificate (the org convention for a device outside the cluster, HAS-149):
//trusting exactly the pinned SHA-256 of its certificate, hostname verification dropped - the certificate names the
//television (LG_TV_..., Samsung IP Control G2), not the LAN address it is reached by, and the pinned fingerprint is a
//stronger check than the hostname. Shared by the SSAP client of the LG (HAS-533) and the IP Control of the Samsung
//(HAS-578)
final class PinnedTls {

    private PinnedTls() {
    }

    //the handshake bounded by reactor-netty (10 s) - the LG, whose reading is cut by its own timeout first, as before
    static HttpClient secured(final HttpClient httpClient, final String fingerprint) {
        final SslContext sslContext = sslContextOf(fingerprint);
        return httpClient.secure(spec -> spec.sslContext(sslContext).handlerConfigurator(PinnedTls::withoutHostname));
    }

    //the handshake bounded by the timeout of the television - the Samsung, whose command has no timeout of its own
    static HttpClient secured(final HttpClient httpClient, final String fingerprint, final Duration handshakeTimeout) {
        final SslContext sslContext = sslContextOf(fingerprint);
        return httpClient.secure(spec -> spec.sslContext(sslContext)
            .handshakeTimeout(handshakeTimeout)
            .handlerConfigurator(PinnedTls::withoutHostname));
    }

    private static void withoutHostname(final SslHandler handler) {
        final SSLEngine engine = handler.engine();
        final SSLParameters parameters = engine.getSSLParameters();
        //an empty string, not null - the JDK ignores a null here and keeps verifying
        parameters.setEndpointIdentificationAlgorithm("");
        engine.setSSLParameters(parameters);
    }

    private static SslContext sslContextOf(final String fingerprint) {
        try {
            return SslContextBuilder.forClient()
                .trustManager(FingerprintTrustManagerFactory.builder("SHA-256").fingerprints(fingerprint).build())
                .build();
        } catch (SSLException e) {
            throw new IllegalStateException("The TLS context of a television could not be built", e);
        }
    }
}

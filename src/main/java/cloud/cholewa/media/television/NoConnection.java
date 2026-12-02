package cloud.cholewa.media.television;

import io.netty.channel.ConnectTimeoutException;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.List;

//Whether a failed reading never reached the television - judged by the cause, wherever the client wrapped it; a failure
//after the connection was made (a socket closed, an answer that is not the model) is not one (HAS-533, HAS-542)
final class NoConnection {

    private static final List<Class<? extends Throwable>> CAUSES = List.of(
        ConnectException.class, ConnectTimeoutException.class, NoRouteToHostException.class, UnknownHostException.class);

    private NoConnection() {
    }

    static boolean causedBy(final Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            final Throwable current = cause;
            if (CAUSES.stream().anyMatch(type -> type.isInstance(current))) {
                return true;
            }
        }
        return false;
    }
}

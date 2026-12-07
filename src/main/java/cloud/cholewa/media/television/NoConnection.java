package cloud.cholewa.media.television;

import io.netty.channel.ConnectTimeoutException;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.List;

//Whether a failed reading never reached the television - judged by the cause, wherever the client wrapped it; a failure
//after the connection was made (a socket closed, an answer that is not the model) is not one (HAS-533, HAS-542); the
//Denon amplifier is judged by it too (HAS-579)
public final class NoConnection {

    private static final List<Class<? extends Throwable>> CAUSES = List.of(
        ConnectException.class, ConnectTimeoutException.class, NoRouteToHostException.class, UnknownHostException.class);

    private NoConnection() {
    }

    public static boolean causedBy(final Throwable failure) {
        return CAUSES.stream().anyMatch(type -> causedBy(failure, type));
    }

    //whether a failure has a cause of this type anywhere in its chain
    static boolean causedBy(final Throwable failure, final Class<? extends Throwable> type) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}

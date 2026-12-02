package cloud.cholewa.media.television;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpRequest;

//Takes the Origin header out of the WebSocket upgrade of an LG television (HAS-533). The Netty handshaker adds
//"Origin: https://<address>:3001" by itself and reactor-netty offers no switch for it; the LG closes the socket on an
//http(s) Origin before it answers anything (checked on the television of the house on 2026-12-02 - no Origin, "null" and
//"file://" are answered). Placed after the HTTP codec, so it sees the upgrade request before it is encoded
final class WithoutOrigin extends ChannelOutboundHandlerAdapter {

    static final String NAME = "television.without-origin";

    @Override
    public void write(final ChannelHandlerContext context, final Object message, final ChannelPromise promise)
        throws Exception {
        if (message instanceof HttpRequest request) {
            request.headers().remove(HttpHeaderNames.ORIGIN);
        }
        super.write(context, message, promise);
    }
}

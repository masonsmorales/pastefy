package de.interaapps.pastefy.helper.net;

import io.undertow.Undertow;
import io.undertow.UndertowOptions;
import io.undertow.server.HttpHandler;
import io.undertow.server.HttpServerExchange;
import io.undertow.server.handlers.BlockingHandler;
import io.undertow.server.handlers.RequestBufferingHandler;
import io.undertow.server.protocol.http.HttpContinue;
import io.undertow.util.Headers;
import io.undertow.websockets.core.WebSocketVersion;
import org.javawebstack.http.router.adapter.IHTTPSocketHandler;
import org.javawebstack.http.router.adapter.IHTTPSocketServer;
import org.javawebstack.http.router.undertow.StreamSinkOutputStream;
import org.javawebstack.http.router.undertow.StreamSourceInputStream;
import org.javawebstack.http.router.undertow.UndertowHTTPSocket;
import org.javawebstack.http.router.util.websocket.WebSocketUtil;
import org.xnio.Options;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * The library's Undertow server, except that a request body is read in full before the request gets a worker
 * thread. The library handed every request to a worker first, and the worker then waited on the body, so a few
 * dozen connections that sent headers and then stalled used up every worker and the server stopped answering.
 * Bodies are now collected by Undertow's IO threads, which don't wait, and stalled connections are closed after
 * {@link #IDLE_TIMEOUT_MS}.
 */
public class BufferedUndertowServer implements IHTTPSocketServer {
    /** A connection that sends and receives nothing for this long is closed, mid-request included. */
    public static final int IDLE_TIMEOUT_MS = 5 * 60 * 1000;
    /** Time allowed for a request's headers to arrive. */
    public static final int REQUEST_PARSE_TIMEOUT_MS = 30 * 1000;
    /** A kept-alive connection with no new request for this long is closed. */
    public static final int NO_REQUEST_TIMEOUT_MS = 60 * 1000;
    /** Bodies up to this size are read in full first; larger ones are only allowed when a size limit is off. */
    public static final long MAX_BUFFERED_BYTES = 64L * 1024 * 1024;

    private int port = 80;
    private int maxThreads = 64;
    private LongSupplier bodyLimit = () -> MAX_BUFFERED_BYTES;
    private Undertow server;
    private IHTTPSocketHandler handler;
    private ExecutorService executorService;
    private final Map<Integer, HttpHandler> buffering = new ConcurrentHashMap<>();

    /** The largest body the server accepts (or -1 for no limit); bodies up to it are read before dispatch. */
    public void setBodyLimit(LongSupplier bodyLimit) {
        this.bodyLimit = bodyLimit;
    }

    @Override
    public void setPort(int port) {
        this.port = port;
    }

    @Override
    public int getPort() {
        return port;
    }

    @Override
    public void setMaxThreads(int maxThreads) {
        this.maxThreads = maxThreads;
    }

    @Override
    public void start() throws IOException {
        executorService = new ThreadPoolExecutor(1, maxThreads, 60, TimeUnit.SECONDS, new SynchronousQueue<>());
        HttpHandler blocking = new BlockingHandler(this::handle);
        server = Undertow.builder()
                .addHttpListener(port, "0.0.0.0")
                .setServerOption(Options.KEEP_ALIVE, true)
                .setServerOption(UndertowOptions.IDLE_TIMEOUT, IDLE_TIMEOUT_MS)
                .setServerOption(UndertowOptions.REQUEST_PARSE_TIMEOUT, REQUEST_PARSE_TIMEOUT_MS)
                .setServerOption(UndertowOptions.NO_REQUEST_TIMEOUT, NO_REQUEST_TIMEOUT_MS)
                .setHandler(exchange -> readBodyFirst(exchange, blocking))
                .build();
        server.start();
    }

    private void readBodyFirst(HttpServerExchange exchange, HttpHandler next) throws Exception {
        if (exchange.isRequestComplete()) {
            next.handleRequest(exchange);
            return;
        }
        long limit = bodyLimit.getAsLong();
        long buffered = limit < 0 ? MAX_BUFFERED_BYTES : Math.min(limit, MAX_BUFFERED_BYTES);
        long length = exchange.getRequestContentLength();
        boolean chunked = length < 0;
        // A body over the limit is refused by the app without being read, so it isn't read here either
        if (!chunked && length > buffered) {
            next.handleRequest(exchange);
            return;
        }
        int bufferSize = exchange.getConnection().getByteBufferPool().getBufferSize();
        int maxBuffers = (int) Math.max(1, (buffered + bufferSize - 1) / bufferSize);
        HttpHandler reader = buffering.computeIfAbsent(maxBuffers, n -> new RequestBufferingHandler(next, n));
        if (HttpContinue.requiresContinueResponse(exchange.getRequestHeaders())) {
            // The buffering handler skips "Expect: 100-continue" requests, so answer it first and buffer as usual
            HttpContinue.sendContinueResponse(exchange, new io.undertow.io.IoCallback() {
                @Override
                public void onComplete(HttpServerExchange ex, io.undertow.io.Sender sender) {
                    ex.getRequestHeaders().remove(Headers.EXPECT);
                    try {
                        reader.handleRequest(ex);
                    } catch (Exception e) {
                        ex.setStatusCode(500);
                        ex.endExchange();
                    }
                }

                @Override
                public void onException(HttpServerExchange ex, io.undertow.io.Sender sender, IOException e) {
                    ex.endExchange();
                }
            });
            return;
        }
        reader.handleRequest(exchange);
    }

    private void handle(HttpServerExchange exchange) throws Exception {
        exchange.setDispatchExecutor(executorService);
        if (exchange.getRequestHeaders().contains("sec-websocket-key")) {
            exchange.upgradeChannel((connection, ex) -> handler.handle(new UndertowHTTPSocket(ex,
                    new StreamSourceInputStream(connection.getSourceChannel()),
                    new StreamSinkOutputStream(connection.getSinkChannel()))));
            exchange.putAttachment(WebSocketVersion.ATTACHMENT_KEY, WebSocketVersion.V13);
            if (WebSocketUtil.accept(new UndertowHTTPSocket(exchange, null, null), null))
                return;
            exchange.endExchange();
            return;
        }
        handler.handle(new UndertowHTTPSocket(exchange, null, null));
    }

    @Override
    public void stop() {
        executorService.shutdown();
        server.stop();
    }

    @Override
    public void join() {
        try {
            server.getWorker().awaitTermination();
        } catch (InterruptedException ignored) {
        }
    }

    @Override
    public void setHandler(IHTTPSocketHandler handler) {
        this.handler = handler;
    }

    @Override
    public boolean isWebSocketSupported() {
        return true;
    }
}

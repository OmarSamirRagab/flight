package com.odeysys.common.reissue;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A local stand-in for core-services: canned replies by path, and the requests it received. */
public final class ReissueServer implements AutoCloseable {

    public record Reply(int status, String body, long delayMs) {
        public Reply(int status, String body) {
            this(status, body, 0);
        }
    }

    public final Map<String, Reply> replies = new HashMap<>();
    public final List<String> requests = new ArrayList<>();
    public final List<String> apiKeys = new ArrayList<>();
    private final HttpServer server;

    public ReissueServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requests.add(path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            apiKeys.add(exchange.getRequestHeaders().getFirst("X-API-KEY"));
            Reply reply = replies.getOrDefault(path, new Reply(404, ""));
            if (reply.delayMs() > 0) {
                try {
                    Thread.sleep(reply.delayMs());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            try {
                exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
                exchange.getResponseBody().write(body);
            } catch (IOException ignored) {
                // the client gave up waiting
            }
            exchange.close();
        });
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}

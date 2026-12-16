package com.odeysys.common.flight.client.ndc;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code HttpURLConnection} can silently send a POST again when a kept-alive connection is closed without an answer. For
 * a booking that would be a second ticket.
 */
class NdcIntegrationClientNoRetryTest {

    @Test
    void aPostWhoseConnectionBreaksIsSentOnce() throws Exception {
        AtomicInteger posts = new AtomicInteger();
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("localhost"))) {
            Thread.ofVirtual().start(() -> {
                while (!server.isClosed()) {
                    try (Socket socket = server.accept()) {
                        // The first request is answered and kept alive; any later one is closed without an answer.
                        while (readRequest(socket.getInputStream())) {
                            if (posts.incrementAndGet() > 1) {
                                break;
                            }
                            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                                    + "Connection: keep-alive\r\nContent-Length: 7\r\n\r\n{\"a\":1}")
                                    .getBytes(StandardCharsets.US_ASCII));
                            socket.getOutputStream().flush();
                        }
                    } catch (Exception e) {
                        return;
                    }
                }
            });
            NdcIntegrationClient client = new NdcIntegrationClient(JsonMapper.builder().build());
            NdcIntegrationClient.Endpoint endpoint = new NdcIntegrationClient.Endpoint(
                    "http://localhost:" + server.getLocalPort(), "k", "c", 2000, 2000);
            client.post(endpoint, "/warm-up", Map.of("x", 1), Map.class, "corr");

            assertThatThrownBy(() -> client.post(endpoint, "/book", Map.of("x", 1), Map.class, "corr"))
                    .isInstanceOf(NdcIntegrationClient.NdcCallException.class);
            assertThat(posts).hasValue(2);
        }
    }

    private static boolean readRequest(InputStream in) throws Exception {
        StringBuilder head = new StringBuilder();
        while (head.indexOf("\r\n\r\n") < 0) {
            int c = in.read();
            if (c < 0) {
                return false;
            }
            head.append((char) c);
        }
        String lower = head.toString().toLowerCase();
        int at = lower.indexOf("content-length:");
        if (at >= 0) {
            in.readNBytes(Integer.parseInt(lower.substring(at + 15, lower.indexOf("\r\n", at)).trim()));
        } else {
            while (true) {
                StringBuilder size = new StringBuilder();
                int c;
                while ((c = in.read()) != '\n') {
                    size.append((char) c);
                }
                int length = Integer.parseInt(size.toString().trim(), 16);
                in.readNBytes(length + 2);
                if (length == 0) {
                    break;
                }
            }
        }
        return true;
    }
}

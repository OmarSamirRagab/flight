package com.odeysys.common.topup.client;

import com.odeysys.common.topup.client.FawryClient.Status;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** The status call against a local server, as Fawry gets it. */
class FawryClientTest {

    /** Like every stored reference: 16 bytes in base64. */
    private static final String REFERENCE = "a+b/cdefghijklmnopqrst==";

    private HttpServer server;
    private String query;
    private int status = 200;
    private String answer;
    private FawryClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/status", exchange -> {
            query = exchange.getRequestURI().getRawQuery();
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        client = client("http://localhost:" + server.getAddress().getPort() + "/status");
    }

    private static FawryClient client(String statusUrl) {
        return new FawryClient(new FawryProperties("M1", "key", null, statusUrl, null), JsonMapper.builder().build());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void asksForTheReferenceEncodedOnce() {
        answer = "{\"orderStatus\":\"PAID\",\"paymentAmount\":100.5,\"fawryRefNumber\":\"963\",\"merchantRefNumber\":\"" + REFERENCE + "\"}";
        Status found = client.status(REFERENCE);
        assertThat(query).isEqualTo("merchantCode=M1&merchantRefNumber=a%2Bb%2Fcdefghijklmnopqrst%3D%3D&signature="
                + FawryClient.sha256("M1" + REFERENCE + "key"));
        assertThat(found.known()).isTrue();
        assertThat(found.orderStatus()).isEqualTo("PAID");
        assertThat(found.paymentAmount()).isEqualByComparingTo(new BigDecimal("100.50"));
        assertThat(found.fawryRefNumber()).isEqualTo("963");
    }

    @Test
    void saysWhyThereIsNoStatus() {
        status = 400;
        answer = "{\"code\":\"9938\",\"description\":\"Order not found\",\"reason\":\"x\"}";
        assertThat(client.status(REFERENCE)).isEqualTo(new Status(false, null, null, null, "Order not found"));
        status = 500;
        answer = "<html>";
        assertThat(client.status(REFERENCE).message()).isEqualTo("Fawry payment failed");
        assertThat(client("").status(REFERENCE).message()).isEqualTo("Fawry is not configured");
        server.stop(0);
        assertThat(client.status(REFERENCE).message()).isEqualTo("Fawry is not reachable");
    }
}

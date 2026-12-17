package com.odeysys.portal.topup.client;

import com.odeysys.common.bookingpayment.client.BankGateway.Authorization;
import com.odeysys.common.bookingpayment.client.BankGateway.Request;
import com.odeysys.common.bookingpayment.client.BankGateway.Result;
import com.odeysys.common.bookingpayment.client.BankGateway.Session;
import com.odeysys.common.bookingpayment.client.BankGateway.Settlement;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.portal.topup.client.PaymentGatewayProperties.MpgsAccount;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Against a local stand-in for the Mastercard gateway; no real gateway is ever called. */
class MpgsBankGatewayTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String AUTHORIZED = order("AUTHORIZED", "112.00", "0.00", "EGP");

    private record Sent(String method, String path, String body) {
    }

    private HttpServer server;
    private final List<Sent> sent = new ArrayList<>();
    /** Answers of GET and of PUT/POST, in order; "" answers 500. */
    private final Deque<String> reads = new ArrayDeque<>();
    private final Deque<String> writes = new ArrayDeque<>();
    private MpgsBankGateway gateway;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            sent.add(new Sent(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), body));
            String answer = ("GET".equals(exchange.getRequestMethod()) ? reads : writes).poll();
            byte[] bytes = (answer == null ? "" : answer).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(bytes.length == 0 ? 500 : 200, bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        String base = "http://localhost:" + server.getAddress().getPort();
        MpgsAccount account = new MpgsAccount(base + "/session", base + "/order/{orderId}",
                base + "/order/{orderId}/transaction/{transactionId}", "M1", "Shop", "merchant.M1", "test", 5000);
        MpgsAccount empty = new MpgsAccount("", "", "", "", null, "", "", null);
        gateway = new MpgsBankGateway(new MpgsClient(new PaymentGatewayProperties(Map.of("banque-misr", account,
                "credit-agricole", account, "credit-agricole-USD", empty), null), JSON));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private static String order(String status, String authorized, String captured, String currency) {
        return """
                {"id":"ODY-TR1","status":"%s","currency":"%s","totalAuthorizedAmount":%s,"totalCapturedAmount":%s,
                 "transaction":[{"result":"SUCCESS","transaction":{"id":"auth3ds","type":"AUTHENTICATION"}},
                                {"result":"FAILURE","transaction":{"id":"t1","type":"AUTHORIZATION"}},
                                {"result":"SUCCESS","transaction":{"id":"t2","type":"AUTHORIZATION"}}]}"""
                .formatted(status, currency, authorized, captured);
    }

    private static Request request(PaymentMode mode) {
        return new Request(mode, "EGP", "ODY-TR1", new BigDecimal("112"));
    }

    private static final Request MISR = request(PaymentMode.BANQUE_MISR);

    @Test
    void anAccountWithoutSettingsIsNotAvailable() {
        assertThat(gateway.available(PaymentMode.BANQUE_MISR, "EGP")).isTrue();
        assertThat(gateway.available(PaymentMode.CREDIT_AGRICOLE, "USD")).isFalse();
    }

    @Test
    void creditAgricoleSetsTheAmountAndTheReturnPageOnTheServer() {
        writes.add("{\"result\":\"SUCCESS\",\"successIndicator\":\"proof\",\"session\":{\"id\":\"S1\"}}");
        Session session = gateway.open(request(PaymentMode.CREDIT_AGRICOLE), "ORD", "https://f/pay", "https://f/no")
                .orElseThrow();
        assertThat(session.sessionId()).isEqualTo("S1");
        assertThat(session.successIndicator()).isEqualTo("proof");
        assertThat(session.amount()).isEqualTo("112.00");
        assertThat(session.checkoutScriptUrl()).endsWith("/static/checkout/checkout.min.js");
        assertThat(session.toString()).doesNotContain("proof");
        JsonNode body = JSON.readTree(sent.getFirst().body());
        assertThat(body.path("order").path("amount").asString()).isEqualTo("112.00");
        assertThat(body.path("interaction").path("operation").asString()).isEqualTo("AUTHORIZE");
        assertThat(body.path("interaction").path("returnUrl").asString()).isEqualTo("https://f/pay?txnref=ODY-TR1");
    }

    @Test
    void aSessionWithoutAProofIsNotUsed() {
        writes.add("{\"result\":\"SUCCESS\",\"session\":{\"id\":\"S1\"}}");
        assertThat(gateway.open(MISR, "ORD", null, null)).isEmpty();
    }

    @Test
    void onlyTheExactAmountAndCurrencyIsAuthorized() {
        reads.add(AUTHORIZED);
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.AUTHORIZED);
        reads.add(order("AUTHORIZED", "1.00", "0.00", "EGP"));
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.WRONG_AMOUNT);
        reads.add(order("AUTHORIZED", "112.00", "0.00", "USD"));
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.WRONG_AMOUNT);
        reads.add(order("CAPTURED", "112.00", "112.00", "EGP"));
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.WRONG_AMOUNT);
        reads.add(order("FAILED", "0.00", "0.00", "EGP"));
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.NOT_AUTHORIZED);
        reads.add("");
        assertThat(gateway.verify(MISR)).isEqualTo(Authorization.UNREACHABLE);
    }

    @Test
    void aCaptureTakesTheExpectedAmount() {
        reads.add(AUTHORIZED);
        writes.add("""
                {"result":"SUCCESS","order":{"id":"ODY-TR1","status":"CAPTURED","totalCapturedAmount":112.00},
                 "transaction":{"receipt":"r1","authorizationCode":"a1"}}""");
        Settlement settlement = gateway.capture(MISR);
        assertThat(settlement.result()).isEqualTo(Result.DONE);
        assertThat(settlement.receipt()).isEqualTo("r1");
        assertThat(settlement.calls()).extracting("requestType").containsExactly("Authorization", "Capture");
        assertThat(sent.getLast().path()).isEqualTo("/order/ODY-TR1/transaction/capture-1");
        assertThat(JSON.readTree(sent.getLast().body()).path("transaction").path("amount").asString())
                .isEqualTo("112.00");
    }

    @Test
    void aCaptureWithoutAnAnswerIsSettledByReadingNotBySendingAgain() {
        reads.add(AUTHORIZED);
        writes.add("");
        reads.add(order("CAPTURED", "112.00", "112.00", "EGP"));
        assertThat(gateway.capture(MISR).result()).isEqualTo(Result.DONE);

        reads.add(AUTHORIZED);
        writes.add("");
        reads.add(AUTHORIZED);
        assertThat(gateway.capture(MISR).result()).isEqualTo(Result.UNKNOWN);

        reads.add(AUTHORIZED);
        writes.add("{\"result\":\"FAILURE\",\"order\":{\"status\":\"AUTHORIZED\"}}");
        reads.add(AUTHORIZED);
        assertThat(gateway.capture(MISR).result()).isEqualTo(Result.REFUSED);
        assertThat(sent.stream().filter(s -> "PUT".equals(s.method()))).hasSize(3);
    }

    @Test
    void aReleaseVoidsTheSuccessfulAuthorization() {
        reads.add(AUTHORIZED);
        writes.add("{\"result\":\"SUCCESS\",\"order\":{\"status\":\"CANCELLED\"}}");
        Settlement settlement = gateway.release(MISR);
        assertThat(settlement.result()).isEqualTo(Result.DONE);
        assertThat(settlement.orderStatus()).isEqualTo("CANCELLED");
        assertThat(sent.getLast().path()).isEqualTo("/order/ODY-TR1/transaction/void-1");
        JsonNode body = JSON.readTree(sent.getLast().body());
        assertThat(body.path("apiOperation").asString()).isEqualTo("VOID");
        assertThat(body.path("transaction").path("targetTransactionId").asString()).isEqualTo("t2");
    }

    @Test
    void aReleaseWithoutAClearAnswerIsUnknownOrRefused() {
        reads.add("");
        assertThat(gateway.release(MISR).result()).isEqualTo(Result.UNKNOWN);

        reads.add(AUTHORIZED);
        writes.add("");
        reads.add(AUTHORIZED);
        assertThat(gateway.release(MISR).result()).isEqualTo(Result.UNKNOWN);

        reads.add(AUTHORIZED);
        writes.add("");
        reads.add(order("CANCELLED", "0.00", "0.00", "EGP"));
        assertThat(gateway.release(MISR).result()).isEqualTo(Result.DONE);

        reads.add(AUTHORIZED);
        writes.add("{\"result\":\"FAILURE\"}");
        reads.add(AUTHORIZED);
        assertThat(gateway.release(MISR).result()).isEqualTo(Result.REFUSED);
    }
}

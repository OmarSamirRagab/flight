package com.odeysys.common.bookingdetails.client;

import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.service.RefundFixtures;
import com.odeysys.common.flight.client.ndc.NdcIntegrationClient;
import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.model.SupplierAccount;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.odeysys.common.bookingdetails.service.RefundFixtures.amount;
import static org.assertj.core.api.Assertions.assertThat;

/** Both refund services against a local HTTP server; no real supplier is called. */
class AfterSalesClientTest {

    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(tools.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();

    private record Reply(int status, String body) {}

    private final Map<String, Reply> replies = new HashMap<>();
    private final List<String> requests = new ArrayList<>();
    private final NdcAfterSalesClient ndc = new NdcAfterSalesClient(new NdcSupplierCatalog(),
            new NdcIntegrationClient(JSON), JSON);
    private final CoreServiceRefundClient core = new CoreServiceRefundClient(JSON);
    private final RefundBooking ajet = RefundFixtures.booking("AJet");
    private final RefundBooking sabre = RefundFixtures.booking("Sabre");
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requests.add(path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Reply reply = replies.getOrDefault(path, new Reply(404, ""));
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(reply.status(), body.length == 0 ? -1 : body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    // ---------------------------------------------------------------- void

    @Test
    void voidNamesEachTicketOnceAndReturnsTheVoidedOnes() {
        reply(NdcAfterSalesClient.VOID_PATH, 200, "{\"voided\":true,\"voidedTickets\":[{\"ticketNumber\":\"176-0001\"}]}");
        assertThat(ndc.voidTickets(account(), ajet, List.of(1, 3), "c"))
                .isEqualTo(new SupplierAnswer.Voided(List.of("176-0001")));
        assertThat(requests).hasSize(1).first().asString()
                .contains("\"pnr\":\"AIRPNR\",\"gdsPnr\":\"SUPPNR\",\"bookingToken\":\"SUP-ORDER\",\"voidTickets\":["
                        + "{\"ticketStatus\":\"None\",\"ticketNumber\":\"176-0001\",\"carrierCode\":\"EK\"},"
                        + "{\"ticketStatus\":\"None\",\"ticketNumber\":\"176-0003\",\"carrierCode\":\"EK\"}],"
                        + "\"surName\":\"Last2\"");
    }

    @ParameterizedTest(name = "{0} {1}: unknown={2}")
    @CsvSource(delimiter = '|', value = {
            "200|{\"voided\":false,\"voidedTickets\":[]}|false",
            "200|{\"voided\":true,\"voidedTickets\":[]}|true",
            "200|{}|true",
            "200||true",
            "200|not json|true",
            "400|{\"errorCode\":\"E1\",\"errorMessage\":\"Too late\"}|false",
            "404||false",
            "500|{\"errorCode\":\"E1\",\"errorMessage\":\"Too late\"}|false",
            "500|{\"errorCode\":\"NDC-INT-UNC-Z9999\",\"errorMessage\":\"Oops\"}|true",
            "500||true",
            "504|{\"errorCode\":\"E1\",\"errorMessage\":\"Too late\"}|true"})
    void voidAnswers(int status, String body, boolean unknown) {
        reply(NdcAfterSalesClient.VOID_PATH, status, body == null ? "" : body);
        assertThat(ndc.voidTickets(account(), ajet, List.of(1), "c"))
                .isInstanceOf(unknown ? SupplierAnswer.Unknown.class : SupplierAnswer.Refused.class);
        assertThat(requests).hasSize(1);
    }

    @Test
    void aConnectionThatWasNeverMadeIsNotAnUnknownOutcome() {
        server.stop(0);
        assertThat(ndc.voidTickets(account(), ajet, List.of(1), "c")).isInstanceOf(SupplierAnswer.Refused.class);
        assertThat(core.refund(account(), sabre, "T", "c")).isInstanceOf(SupplierAnswer.Refused.class);
    }

    // ---------------------------------------------------------------- NDC refund

    @Test
    void ndcQuoteNamesThePassengersByTheSuppliersIds() {
        reply(NdcAfterSalesClient.RETRIEVE_PATH, 200, "{\"tickets\":{\"PAX1\":{\"ticketNumber\":\"1760001\"},"
                + "\"PAX2\":{\"ticketNumber\":\"176 0002\"}}}");
        reply(NdcAfterSalesClient.QUOTE_PATH, 200, "{\"isRefundable\":true,\"refundToken\":\"tok\","
                + "\"totalRefund\":{\"amount\":600,\"currency\":\"USD\"},\"totalBaseAmount\":{\"amount\":700},"
                + "\"totalRefundableTax\":{\"amount\":100},\"quoteExpiresAt\":\"soon\","
                + "\"refundTargets\":[{\"paxId\":\"pax2\",\"totalRefund\":{\"amount\":600}}]}");

        QuoteAnswer quote = ndc.quote(account(), ajet, List.of(2), "c");

        assertThat(quote.original()).isEqualByComparingTo("800");
        assertThat(quote.penalty()).isEqualByComparingTo("200");
        assertThat(quote.passengers()).singleElement().satisfies(p -> assertThat(p.passengerNo()).isEqualTo(2));
        assertThat(requests.get(1)).contains("\"refundTargets\":[{\"paxId\":\"PAX2\",\"ticketNumber\":\"176 0002\"}]");
        assertThat(NdcRefundToken.decode(quote.refundToken())).hasValueSatisfying(token -> {
            assertThat(token.refundToken()).isEqualTo("tok");
            assertThat(token.amount()).isEqualByComparingTo("600");
            assertThat(token.partial()).isTrue();
        });
    }

    @Test
    void ndcQuoteRefusals() {
        reply(NdcAfterSalesClient.RETRIEVE_PATH, 200, "{\"tickets\":{\"PAX1\":{\"ticketNumber\":\"9\"}}}");
        assertThat(ndc.quote(account(), ajet, List.of(2), "c").error())
                .isEqualTo("Ticket number 176-0002 was not found on the supplier booking (1 tickets).");
        RefundBooking ethiopian = RefundFixtures.booking("EthiopianEGY");
        assertThat(ndc.quote(account(), ethiopian, List.of(2), "c").error())
                .isEqualTo(NdcAfterSalesClient.PARTIAL_NOT_SUPPORTED);
        reply(NdcAfterSalesClient.QUOTE_PATH, 200, "{\"isRefundable\":false}");
        assertThat(ndc.quote(account(), ethiopian, List.of(1, 2, 3), "c").error())
                .isEqualTo(NdcAfterSalesClient.NOT_REFUNDABLE);
    }

    @Test
    void readsATokenWrittenByLegacy() {
        // NDCRefundTokenCodec.encode("abc", 120.5, 9.5, "USD", true)
        String legacy = "NDCR1.eyJyZWZ1bmRUb2tlbiI6ImFiYyIsImFtb3VudCI6MTIwLjUsInBlbmFsdHkiOjkuNSwiY3VycmVuY3kiOiJVU0Qi"
                + "LCJwYXJ0aWFsIjp0cnVlfQ";
        assertThat(NdcRefundToken.decode(legacy))
                .contains(new NdcRefundToken("abc", amount("120.5"), amount("9.5"), "USD", true));
        assertThat(new NdcRefundToken("abc", amount("120.5"), amount("9.5"), "USD", true).encode()).isEqualTo(legacy);
        assertThat(NdcRefundToken.decode("core-token")).isEmpty();
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource({"Cancelled, Refunded", "PartiallyCancelled, Refunded", "Failed, Refused", "NonCancel, Refused",
            "Pending, Unknown", ", Unknown"})
    void ndcRefundStatuses(String status, String answer) {
        reply(NdcAfterSalesClient.REFUND_PATH, 200, status == null ? "{}"
                : "{\"cancellationStatus\":\"" + status + "\"}");
        String token = new NdcRefundToken("tok", amount("600"), amount("200"), "USD", false).encode();
        SupplierAnswer result = ndc.refund(account(), ajet, token, "c");
        assertThat(result.getClass().getSimpleName()).isEqualTo(answer);
        if (result instanceof SupplierAnswer.Refunded refunded) {
            assertThat(refunded.amount()).isEqualByComparingTo("600");
            assertThat(refunded.penalty()).isEqualByComparingTo("200");
        }
        assertThat(requests).hasSize(1).first().asString()
                .contains("\"refundToken\":\"tok\",\"expectedRefundAmount\":{\"amount\":600,\"currency\":\"USD\"}");
    }

    @Test
    void aForeignRefundTokenIsNeverSent() {
        assertThat(ndc.refund(account(), ajet, "core-token", "c"))
                .isEqualTo(new SupplierAnswer.Refused(NdcAfterSalesClient.INVALID_TOKEN));
        assertThat(requests).isEmpty();
    }

    // ---------------------------------------------------------------- core-services refund

    @Test
    void coreQuote() {
        reply("/" + CoreServiceRefundClient.QUOTE_PATH, 200, "{\"quote\":{\"providerId\":\"SABRE_ATPCO\",\"actionType\":"
                + "\"REFUND\",\"refundToken\":\"T\",\"originalAmount\":{\"amount\":800,\"currency\":\"USD\"},"
                + "\"moneyBackAmount\":{\"amount\":600.5,\"currency\":\"USD\"},\"cancellationPenalty\":{\"amount\":199.5}}}");
        QuoteAnswer quote = core.quote(account(), sabre, List.of(1), "c");
        assertThat(quote.isFailed()).isFalse();
        assertThat(quote.moneyBack()).isEqualByComparingTo("600.5");
        assertThat(requests).singleElement().asString().endsWith("{\"providerId\":\"SABRE_ATPCO\",\"recordLocator\":"
                + "\"SUPPNR\",\"providerOrderId\":\"SUP-ORDER\",\"credential\":\"PCC1\",\"passengerLastName\":\"Last2\","
                + "\"passengerNo\":[1],\"passengers\":[{\"number\":1,\"ticketNumbers\":[\"176-0001\"]}]}");

        reply("/" + CoreServiceRefundClient.QUOTE_PATH, 409, "{\"status\":409,\"errorMessage\":\"Not refundable\"}");
        assertThat(core.quote(account(), sabre, List.of(1), "c"))
                .isEqualTo(QuoteAnswer.failed(409, "Not refundable"));
    }

    @ParameterizedTest(name = "{0} {1}: {2}")
    @CsvSource(delimiter = '|', value = {
            "200|{\"result\":{\"status\":\"COMPLETED\",\"amountProcessed\":{\"amount\":600},\"cancellationPenalty\":{\"amount\":200}}}|Refunded",
            "200|{\"result\":{\"status\":\"FAILED\"}}|Refused",
            "200|{\"result\":{\"status\":\"PENDING\"}}|Unknown",
            "200|{}|Unknown",
            "200||Unknown",
            "409|{\"errorMessage\":\"Expired\"}|Refused",
            "500|{\"errorCode\":\"E\",\"errorMessage\":\"Oops\"}|Unknown"})
    void coreRefundAnswers(int status, String body, String answer) {
        reply("/" + CoreServiceRefundClient.REFUND_PATH, status, body == null ? "" : body);
        assertThat(core.refund(account(), sabre, "T", "c").getClass().getSimpleName()).isEqualTo(answer);
        assertThat(requests).hasSize(1);
    }

    @Test
    void aRefundWithoutAmountsMustBeChecked() {
        reply("/" + CoreServiceRefundClient.REFUND_PATH, 200, "{\"result\":{\"status\":\"COMPLETED\"}}");
        assertThat(core.refund(account(), sabre, "T", "c"))
                .isInstanceOfSatisfying(SupplierAnswer.Refunded.class, r -> assertThat(r.complete()).isFalse());
    }

    private void reply(String path, int status, String body) {
        replies.put(path, new Reply(status, body));
    }

    private SupplierAccount account() {
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        return new SupplierAccount(5, "AJet", 2, 12, "X", "USD", 0, 2000, 2000, Map.of("NDC_URL", url, "X_API_KEY", "k",
                "CLIENT_ID", "c", "CORESERVICE_URL", url, "CORESERVICE_X_API_KEY", "k", "PCC_NAME", "PCC1"));
    }
}

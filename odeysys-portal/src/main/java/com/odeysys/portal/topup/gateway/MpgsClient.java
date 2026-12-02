package com.odeysys.portal.topup.gateway;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Mastercard Payment Gateway (MPGS) REST calls used by Banque Misr and Credit Agricole (port of legacy
 * {@code BanqueMisrPaymentUtil} / {@code CreditAgricolePaymentUtil}): create the checkout session, retrieve the order
 * and capture the authorized amount. HTTP Basic auth with the merchant API user.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MpgsClient {

    private final PaymentGatewayProperties properties;
    private final JsonMapper jsonMapper;

    public record Session(boolean created, String sessionId, String successIndicator, String rawResponse) {
    }

    public record Capture(boolean captured, String rawOrder, String rawCapture, String receipt, String authorizationCode,
                          String orderStatus) {
    }

    /** The account for a gateway and currency: {@code <key>-<currency>} first, then {@code <key>}. */
    public Optional<PaymentGatewayProperties.MpgsAccount> account(String key, String currency) {
        Map<String, PaymentGatewayProperties.MpgsAccount> accounts = properties.mpgs() == null ? Map.of() : properties.mpgs();
        return Optional.ofNullable(accounts.getOrDefault(key + "-" + currency, accounts.get(key)));
    }

    /**
     * Banque Misr (lightbox): {@code CREATE_CHECKOUT_SESSION}; the amount is set by the browser checkout, so the
     * capture step checks it against the expected total. Credit Agricole (hosted): {@code INITIATE_CHECKOUT} with the
     * amount and the return URL.
     */
    public Session createSession(PaymentGatewayProperties.MpgsAccount account, boolean hosted, String orderId,
                                 String description, BigDecimal amount, String currency, String returnUrl,
                                 String cancelUrl) {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("currency", currency);
        order.put("id", orderId);
        Map<String, Object> interaction = new LinkedHashMap<>();
        interaction.put("operation", "AUTHORIZE");
        Map<String, Object> body = new LinkedHashMap<>();
        if (hosted) {
            order.put("amount", amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
            order.put("description", description);
            interaction.put("merchant", Map.of("name", account.merchantName() == null ? "" : account.merchantName()));
            interaction.put("returnUrl", returnUrl);
            if (cancelUrl != null) {
                interaction.put("cancelUrl", cancelUrl);
            }
            body.put("apiOperation", "INITIATE_CHECKOUT");
            body.put("checkoutMode", "WEBSITE");
        } else {
            body.put("apiOperation", "CREATE_CHECKOUT_SESSION");
        }
        body.put("interaction", interaction);
        body.put("order", order);
        Optional<JsonNode> response = call(account, "POST", account.sessionUrl(), body);
        if (response.isEmpty() || !"SUCCESS".equals(text(response.get(), "result"))) {
            return new Session(false, null, null, response.map(JsonNode::toString).orElse(null));
        }
        JsonNode json = response.get();
        return new Session(true, text(json.path("session"), "id"), text(json, "successIndicator"), json.toString());
    }

    /**
     * Retrieves the order, checks it was authorized for exactly {@code expectedAmount} in {@code currency}, then
     * captures that amount with a fixed capture transaction id (the gateway refuses a second capture with the same id).
     */
    public Capture capture(PaymentGatewayProperties.MpgsAccount account, String orderId, BigDecimal expectedAmount,
                           String currency) {
        Optional<JsonNode> order = call(account, "GET", account.orderUrl().replace("{orderId}", orderId), null);
        if (order.isEmpty()) {
            return new Capture(false, null, null, null, null, null);
        }
        JsonNode orderJson = order.get();
        BigDecimal authorized = decimal(orderJson, "totalAuthorizedAmount");
        boolean amountMatches = authorized != null && authorized.compareTo(expectedAmount.setScale(2, RoundingMode.HALF_UP)) == 0
                && currency.equalsIgnoreCase(text(orderJson, "currency"));
        if (!amountMatches || !orderId.equals(text(orderJson, "id"))) {
            log.warn("[MpgsClient][capture] order {} authorized {} {} does not match expected {} {}", orderId, authorized,
                    text(orderJson, "currency"), expectedAmount, currency);
            return new Capture(false, orderJson.toString(), null, null, null, text(orderJson, "status"));
        }
        Map<String, Object> body = Map.of("apiOperation", "CAPTURE",
                "transaction", Map.of("amount", authorized.toPlainString(), "currency", currency));
        String url = account.captureUrl().replace("{orderId}", orderId).replace("{transactionId}", "capture-1");
        Optional<JsonNode> capture = call(account, "PUT", url, body);
        if (capture.isEmpty()) {
            return new Capture(false, orderJson.toString(), null, null, null, text(orderJson, "status"));
        }
        JsonNode result = capture.get();
        JsonNode resultOrder = result.path("order");
        BigDecimal captured = decimal(resultOrder, "totalCapturedAmount");
        boolean ok = "SUCCESS".equals(text(result, "result")) && "CAPTURED".equals(text(resultOrder, "status"))
                && captured != null && captured.compareTo(authorized) == 0 && orderId.equals(text(resultOrder, "id"));
        JsonNode transaction = result.path("transaction");
        return new Capture(ok, orderJson.toString(), result.toString(), text(transaction, "receipt"),
                text(transaction, "authorizationCode"), text(resultOrder, "status"));
    }

    private Optional<JsonNode> call(PaymentGatewayProperties.MpgsAccount account, String method, String url,
                                    Object body) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        Duration timeout = Duration.ofMillis(account.timeoutMs() == null ? 30_000 : account.timeoutMs());
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        String auth = Base64.getEncoder().encodeToString((account.username() + ":" + account.password())
                .getBytes(StandardCharsets.UTF_8));
        RestClient client = RestClient.builder().requestFactory(factory)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + auth)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .build();
        try {
            String response = switch (method) {
                case "GET" -> client.get().uri(url).retrieve().body(String.class);
                case "PUT" -> client.put().uri(url).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
                default -> client.post().uri(url).contentType(MediaType.APPLICATION_JSON).body(body).retrieve().body(String.class);
            };
            return response == null ? Optional.empty() : Optional.of(jsonMapper.readTree(response));
        } catch (RestClientResponseException e) {
            log.error("[MpgsClient][call] {} {} -> {} {}", method, url, e.getStatusCode(), e.getResponseBodyAsString());
            return Optional.empty();
        } catch (RuntimeException e) {
            log.error("[MpgsClient][call] {} {} failed", method, url, e);
            return Optional.empty();
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        try {
            return new BigDecimal(value.asString()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

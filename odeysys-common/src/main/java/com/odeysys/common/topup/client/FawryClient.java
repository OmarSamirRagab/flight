package com.odeysys.common.topup.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fawry "pay at Fawry" charge and status calls (port of legacy {@code FawryRepositoryImpl}): same request fields and
 * SHA-256 signatures.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FawryClient {

    private final FawryProperties fawry;
    private final JsonMapper jsonMapper;

    public record Charge(boolean ok, String referenceNumber, BigDecimal amount, String message) {
    }

    /** {@code known} false when Fawry gave no status; {@code message} then says why. */
    public record Status(boolean known, String orderStatus, BigDecimal paymentAmount, String fawryRefNumber, String message) {
    }

    public Charge charge(String merchantRefNum, int customerId, String mobile, String email, BigDecimal amount,
                         long expiryEpochMillis) {
        String amountText = amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("merchantCode", fawry.merchantCode());
        body.put("merchantRefNum", merchantRefNum);
        body.put("customerProfileId", String.valueOf(customerId));
        body.put("paymentMethod", "PayAtFawry");
        body.put("customerMobile", mobile);
        body.put("customerEmail", email);
        body.put("orderWebHookUrl", fawry.callbackUrl());
        body.put("amount", amountText);
        body.put("paymentExpiry", expiryEpochMillis);
        body.put("description", "Topup");
        body.put("language", "eg");
        body.put("chargeItems", List.of(Map.of("itemId", "Topup1", "description", "Topup", "price", amountText,
                "quantity", 1)));
        body.put("signature", sha256(fawry.merchantCode() + merchantRefNum + customerId + "PayAtFawry" + amountText
                + fawry.secureKey()));
        try {
            String response = client().post().uri(fawry.paymentUrl()).contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(String.class);
            JsonNode json = jsonMapper.readTree(response);
            if (json.path("statusCode").asInt() != 200) {
                return new Charge(false, null, null, json.path("statusDescription").asString());
            }
            return new Charge(true, json.path("referenceNumber").asString(),
                    new BigDecimal(json.path("paymentAmount").asString(amountText)), null);
        } catch (RestClientResponseException e) {
            return new Charge(false, null, null, errorDescription(e.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            log.error("[FawryClient][charge] failed for {}", merchantRefNum, e);
            return new Charge(false, null, null, "Fawry is not reachable");
        }
    }

    /** The status Fawry has for a payment (authoritative; callbacks are re-checked against it). */
    public Status status(String merchantRefNum) {
        if (fawry.statusUrl() == null || fawry.statusUrl().isBlank()) {
            log.error("[FawryClient][status] odeysys.payment.fawry.status-url is not set");
            return unknown("Fawry is not configured");
        }
        try {
            // A URI, not a string (which the client would encode a second time): the reference is base64, with + / and =.
            URI uri = UriComponentsBuilder.fromUriString(fawry.statusUrl())
                    .queryParam("merchantCode", "{code}")
                    .queryParam("merchantRefNumber", "{reference}")
                    .queryParam("signature", "{signature}")
                    .encode()
                    .buildAndExpand(fawry.merchantCode(), merchantRefNum,
                            sha256(fawry.merchantCode() + merchantRefNum + fawry.secureKey()))
                    .toUri();
            JsonNode json = jsonMapper.readTree(client().get().uri(uri).retrieve().body(String.class));
            String amount = json.path("paymentAmount").asString(null);
            return new Status(true, json.path("orderStatus").asString(null),
                    amount == null ? null : new BigDecimal(amount).setScale(2, RoundingMode.HALF_UP),
                    json.path("fawryRefNumber").asString(null), null);
        } catch (RestClientResponseException e) {
            log.warn("[FawryClient][status] {} refused with {}: {}", merchantRefNum, e.getStatusCode(), e.getResponseBodyAsString());
            return unknown(errorDescription(e.getResponseBodyAsString()));
        } catch (RuntimeException e) {
            log.error("[FawryClient][status] failed for {}", merchantRefNum, e);
            return unknown("Fawry is not reachable");
        }
    }

    private static Status unknown(String message) {
        return new Status(false, null, null, null, message);
    }

    private String errorDescription(String body) {
        try {
            // The charge call names it statusDescription, the status call description.
            JsonNode json = jsonMapper.readTree(body);
            return Optional.ofNullable(json.path("statusDescription").asString(null))
                    .or(() -> Optional.ofNullable(json.path("description").asString(null)))
                    .orElse("Fawry payment failed");
        } catch (RuntimeException e) {
            return "Fawry payment failed";
        }
    }

    private static RestClient client() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder().requestFactory(factory).build();
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

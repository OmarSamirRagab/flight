package com.odeysys.common.bookingdetails.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/**
 * The refund token given to the frontend for an NDC quote: the service's token with the quoted amounts, in the format
 * of legacy {@code NDCRefundTokenCodec}, so that a quote of either application can be executed by the other. It is not
 * signed: the service refuses an {@code amount} that differs from its own token's.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record NdcRefundToken(String refundToken, BigDecimal amount, BigDecimal penalty, String currency, boolean partial) {

    private static final String PREFIX = "NDCR1.";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    String encode() {
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(JSON.writeValueAsBytes(this));
    }

    static Optional<NdcRefundToken> decode(String token) {
        if (token == null || !token.startsWith(PREFIX)) {
            return Optional.empty();
        }
        try {
            String json = new String(Base64.getUrlDecoder().decode(token.substring(PREFIX.length())),
                    StandardCharsets.UTF_8);
            return Optional.of(JSON.readValue(json, NdcRefundToken.class))
                    .filter(t -> t.refundToken() != null && !t.refundToken().isBlank() && t.amount() != null
                            && t.amount().signum() >= 0 && (t.penalty() == null || t.penalty().signum() >= 0));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}

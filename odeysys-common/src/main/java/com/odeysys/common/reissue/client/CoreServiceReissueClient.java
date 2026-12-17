package com.odeysys.common.reissue.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.reissue.ReissueMessages;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The reissue calls to core-services, port of ttesb-tt {@code CoreServiceOperation} and its reissue operations
 * (eligibility, reshop, reprice, exchange). Never throws: an answer carries either the body or the error legacy wrote
 * on its response bean. Never retries.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoreServiceReissueClient {

    public static final String ELIGIBILITY_PATH = "/api/v1/reissue/eligibility";
    public static final String RESHOP_PATH = "/api/v1/reissue/reshop";
    public static final String REPRICE_PATH = "/api/v1/reissue/reprice";
    public static final String EXCHANGE_PATH = "/api/v1/reissue/exchange";

    /** Legacy {@code CoreServiceErrorCodes}. */
    public static final String CORE_SERVICE_ERROR = "CORE_SERVICE_ERROR";
    public static final String SUPPLIER_REJECTED_EXCHANGE = "SUPPLIER_REJECTED_EXCHANGE";
    public static final String EXCHANGE_NOT_PERMITTED = "EXCHANGE_NOT_PERMITTED";
    public static final String NO_EXCHANGE_OPTIONS_AVAILABLE = "NO_EXCHANGE_OPTIONS_AVAILABLE";
    public static final String EXCHANGE_CONTEXT_EXPIRED = "EXCHANGE_CONTEXT_EXPIRED";
    public static final String INVALID_EXCHANGE_CONTEXT = "INVALID_EXCHANGE_CONTEXT";
    public static final String TIMEOUT = "TIMEOUT";

    private static final Pattern CREDENTIAL_SELECTOR = Pattern.compile("[A-Za-z]{2,5}");
    private static final Set<String> REFUSALS = Set.of(SUPPLIER_REJECTED_EXCHANGE, EXCHANGE_NOT_PERMITTED);

    private final JsonMapper jsonMapper;

    /** How the call ended. */
    public enum Delivery {
        /** A 2xx with a readable body. */
        ANSWERED,
        /** Our own setup is incomplete: nothing was sent. */
        NOT_SENT,
        /** A connection could not be opened: nothing was sent. */
        NOT_CONNECTED,
        /** A non-2xx answer. */
        REFUSED,
        /** Sent, but no usable answer (timeout, dropped connection, unreadable body). */
        NO_ANSWER
    }

    /**
     * @param errorCode   core-services' {@code errorCode} as sent, else {@link #CORE_SERVICE_ERROR} or {@link #TIMEOUT}
     * @param message     what legacy put in {@code errorMessage}: one of its fixed texts
     * @param refusalText the supplier's own words, for a refusal only (legacy {@code errorDesc})
     */
    public record Answer<T>(Delivery delivery, T body, int status, String errorCode, String message,
                            String refusalText) {

        public boolean ok() {
            return delivery == Delivery.ANSWERED;
        }

        public boolean is(String code) {
            return code.equals(errorCode);
        }

        /** Legacy {@code StringUtils.defaultIfBlank(errorDesc, errorMessage)}. */
        public String reason() {
            return refusalText != null && !refusalText.isBlank() ? refusalText : message;
        }
    }

    /** Legacy {@code ErrorResponse}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ErrorBody(String errorCode, String errorMessage) {}

    /** What a call is sent with; resolved from the PCC's credential rows. */
    public record Config(String url, String apiKey, String credential, String provider, int connectMs, int readMs) {
        @Override
        public String toString() {
            return "Config[provider=" + provider + "]";
        }
    }

    /** Legacy {@code CoreServicesConfig.resolve}; empty when a row is missing or unusable. */
    public static Optional<Config> config(SupplierAccount account) {
        String url = account.credential("CORESERVICE_URL").map(String::trim).orElse(null);
        String apiKey = account.credential("CORESERVICE_X_API_KEY").map(String::trim).orElse(null);
        String credential = account.credential("PCC_NAME").map(String::trim).orElse(null);
        String provider = ReissueSuppliers.provider(account.supplierName());
        if (url == null || !url.toLowerCase().startsWith("http") || apiKey == null || credential == null
                || !CREDENTIAL_SELECTOR.matcher(credential).matches() || provider == null) {
            return Optional.empty();
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return Optional.of(new Config(url, apiKey, credential, provider,
                millis(account.credential("CORESERVICE_CONNECTION_TIME_OUT").orElse(null)),
                millis(account.credential("CORESERVICE_READ_TIME_OUT").orElse(null))));
    }

    /**
     * @param timed false sends the call without any timeout, as legacy did for the exchange: a timed-out exchange
     *              may still issue tickets
     */
    public <T> Answer<T> call(SupplierAccount account, String path, java.util.function.Function<Config, Object> request,
                              Class<T> type, boolean timed, String correlationId) {
        Config config = config(account).orElse(null);
        if (config == null) {
            log.warn("[CoreServiceReissueClient][call] {} credential={} core-services rows incomplete: CONFIGURATION "
                    + "FAULT, not supplier trouble", path, account.credentialId());
            return new Answer<>(Delivery.NOT_SENT, null, 0, CORE_SERVICE_ERROR, ReissueMessages.CORE_NOT_CONFIGURED,
                    null);
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        if (timed && config.connectMs() > 0) {
            factory.setConnectTimeout(Duration.ofMillis(config.connectMs()));
        }
        if (timed && config.readMs() > 0) {
            factory.setReadTimeout(Duration.ofMillis(config.readMs()));
        }
        String body;
        try {
            RestClient.RequestBodySpec spec = RestClient.builder().requestFactory(factory).build().post()
                    .uri(config.url() + path)
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .header("X-API-KEY", config.apiKey());
            if (correlationId != null && !correlationId.isBlank()) {
                spec = spec.header("X-Correlation-Id", correlationId.trim());
            }
            body = spec.body(jsonMapper.writeValueAsString(request.apply(config))).retrieve().body(String.class);
        } catch (RestClientResponseException e) {
            ErrorBody error = error(e.getResponseBodyAsString());
            String code = error != null && error.errorCode() != null && !error.errorCode().isBlank()
                    ? error.errorCode().trim() : CORE_SERVICE_ERROR;
            String refusal = REFUSALS.contains(code) && error.errorMessage() != null && !error.errorMessage().isBlank()
                    ? error.errorMessage() : null;
            log.info("[CoreServiceReissueClient][call] {} HTTP {} {}", path, e.getStatusCode().value(), code);
            return new Answer<>(Delivery.REFUSED, null, e.getStatusCode().value(), code,
                    ReissueMessages.CORE_GENERIC_ERROR, refusal);
        } catch (ResourceAccessException e) {
            if (connectFailure(e)) {
                log.warn("[CoreServiceReissueClient][call] {} not connected: {}", path, e.getMessage());
                return new Answer<>(Delivery.NOT_CONNECTED, null, 0, CORE_SERVICE_ERROR,
                        ReissueMessages.CORE_GENERIC_ERROR, null);
            }
            boolean timeout = hasCause(e, SocketTimeoutException.class);
            log.warn("[CoreServiceReissueClient][call] {} no answer: {}", path, e.getMessage());
            return new Answer<>(Delivery.NO_ANSWER, null, 0, timeout ? TIMEOUT : CORE_SERVICE_ERROR,
                    timeout ? ReissueMessages.CORE_TIMEOUT : ReissueMessages.CORE_GENERIC_ERROR, null);
        } catch (RestClientException e) {
            log.warn("[CoreServiceReissueClient][call] {} failed: {}", path, e.getMessage());
            return new Answer<>(Delivery.NO_ANSWER, null, 0, CORE_SERVICE_ERROR, ReissueMessages.CORE_GENERIC_ERROR,
                    null);
        }
        try {
            return new Answer<>(Delivery.ANSWERED, body == null || body.isBlank() ? null
                    : jsonMapper.readValue(body, type), 200, null, null, null);
        } catch (JacksonException e) {
            log.warn("[CoreServiceReissueClient][call] {} unreadable answer: {}", path, e.getOriginalMessage());
            return new Answer<>(Delivery.NO_ANSWER, null, 200, CORE_SERVICE_ERROR, ReissueMessages.CORE_GENERIC_ERROR,
                    null);
        }
    }

    private ErrorBody error(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return jsonMapper.readValue(body, ErrorBody.class);
        } catch (JacksonException e) {
            return null;
        }
    }

    private static boolean connectFailure(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof SocketTimeoutException && String.valueOf(t.getMessage()).toLowerCase()
                    .contains("connect timed out")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }

    private static int millis(String value) {
        try {
            int millis = value == null ? 0 : Integer.parseInt(value.trim());
            return Math.max(millis, 0);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

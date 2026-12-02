package com.odeysys.common.flight.connector.ndc;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

/**
 * HTTP client of the internal NDC integration service (port of legacy {@code NDCOperation.callApi}): JSON POST to
 * the credential's {@code NDC_URL} with its {@code x-api-key} and {@code Client-Id}, plus the correlation id.
 * Timeouts come from the supplier credential.
 */
@Component
@RequiredArgsConstructor
public class NdcIntegrationClient {

    static final String CORRELATION_HEADER = "CorrelationId";

    private final JsonMapper jsonMapper;

    /** Endpoint and credentials of one call; {@link #toString()} hides the key. */
    public record Endpoint(String baseUrl, String apiKey, String clientId, int connectTimeoutMs, int readTimeoutMs) {
        @Override
        public String toString() {
            return "Endpoint[" + baseUrl + "]";
        }
    }

    /** Non-2xx answer or no answer from the service. */
    public static class NdcCallException extends RuntimeException {
        private final int status;
        private final String body;

        NdcCallException(int status, String body, String message, Throwable cause) {
            super(message, cause);
            this.status = status;
            this.body = body;
        }

        /** HTTP status, or 0 when the service did not answer (timeout, connection refused). */
        public int status() {
            return status;
        }

        public String body() {
            return body;
        }
    }

    public <T> T post(Endpoint endpoint, String path, Object request, Class<T> responseType, String correlationId) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(endpoint.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(endpoint.readTimeoutMs()));
        String body;
        try {
            body = RestClient.builder().requestFactory(factory).build()
                    .post()
                    .uri(stripTrailingSlash(endpoint.baseUrl()) + path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("x-api-key", endpoint.apiKey())
                    .header("Client-Id", endpoint.clientId())
                    .header(CORRELATION_HEADER, correlationId == null ? "" : correlationId)
                    .body(jsonMapper.writeValueAsString(request))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new NdcCallException(e.getStatusCode().value(), e.getResponseBodyAsString(),
                    "NDC integration service answered " + e.getStatusCode().value(), e);
        } catch (RuntimeException e) {
            throw new NdcCallException(0, null, "NDC integration service unreachable: " + e.getMessage(), e);
        }
        if (body == null || body.isBlank()) {
            throw new NdcCallException(200, body, "NDC integration service sent an empty answer", null);
        }
        return jsonMapper.readValue(body, responseType);
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}

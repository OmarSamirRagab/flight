package com.odeysys.gds;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

/** Posts a SOAP envelope, once. Envelopes hold credentials and passenger data: never logged. */
public final class SoapHttp {

    private SoapHttp() {
    }

    /**
     * @return the answer; null without a body
     * @throws org.springframework.web.client.RestClientException as the call failed; an HTTP error keeps its body
     */
    public static byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String envelope,
                              Consumer<HttpHeaders> headers) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().requestFactory(factory).build().post().uri(url)
                .contentType(new MediaType("text", "xml", StandardCharsets.UTF_8)).headers(headers)
                .body(envelope.getBytes(StandardCharsets.UTF_8)).retrieve().body(byte[].class);
    }
}

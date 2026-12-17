package com.odeysys.gds.sabre;

import com.odeysys.gds.SoapHttp;
import org.springframework.stereotype.Component;

/** The HTTP half of a Sabre call, sent once. The envelope carries the password or the session token: never logged. */
@Component
class SabreSoap {

    /**
     * @return the answer; null without a body
     * @throws org.springframework.web.client.RestClientException as the call failed; an HTTP error keeps its body
     */
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String envelope) {
        return SoapHttp.post(url, connectTimeoutMs, readTimeoutMs, envelope, headers -> { });
    }
}

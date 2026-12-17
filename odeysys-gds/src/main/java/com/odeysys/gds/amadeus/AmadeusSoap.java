package com.odeysys.gds.amadeus;

import com.odeysys.gds.SoapHttp;
import org.springframework.stereotype.Component;

/**
 * The HTTP half of an Amadeus call, sent once, with the action in the SOAPAction header as legacy
 * {@code SOAPCommunicator.invokeHTTPWebService}. The envelope carries the password digest or the session token: never
 * logged.
 */
@Component
class AmadeusSoap {

    /**
     * @return the answer; null without a body
     * @throws org.springframework.web.client.RestClientException as the call failed; an HTTP error keeps its body
     */
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String action, String envelope) {
        return SoapHttp.post(url, connectTimeoutMs, readTimeoutMs, envelope, headers -> headers.set("SOAPAction", action));
    }
}

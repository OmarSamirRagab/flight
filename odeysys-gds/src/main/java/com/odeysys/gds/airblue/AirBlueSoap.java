package com.odeysys.gds.airblue;

import com.odeysys.gds.SoapHttp;
import org.springframework.stereotype.Component;

/**
 * The HTTP half of an AirBlue (Zapways OTA) call, sent once, with the operation's SOAPAction as legacy's JAX-WS client
 * {@code IOTAAir}. The envelope carries the agent's login: never logged.
 */
@Component
class AirBlueSoap {

    /**
     * @return the answer; null without a body
     * @throws org.springframework.web.client.RestClientException as the call failed; an HTTP error keeps its body
     */
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String action, String envelope) {
        return SoapHttp.post(url, connectTimeoutMs, readTimeoutMs, envelope,
                headers -> headers.set("SOAPAction", "\"" + action + "\""));
    }
}

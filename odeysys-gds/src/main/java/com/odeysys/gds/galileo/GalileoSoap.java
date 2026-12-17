package com.odeysys.gds.galileo;

import com.odeysys.gds.SoapHttp;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * SOAP calls to the Travelport Universal API (Galileo). A call is sent once; messages
 * and credentials are never logged here.
 */
@Component
public class GalileoSoap {

    /** Where and as whom to call; {@code toString} hides the password. */
    public record Access(String url, String userName, String password, int connectTimeoutMs, int readTimeoutMs) {

        @Override
        public String toString() {
            return "Access[url=" + url + "]";
        }
    }

    /**
     * @param action {@code SOAPAction}, null for none
     * @return the answer; null without a body
     * @throws org.springframework.web.client.RestClientException as the call failed; an HTTP error keeps its body
     */
    public byte[] post(Access access, String action, String envelope) {
        return SoapHttp.post(access.url(), access.connectTimeoutMs(), access.readTimeoutMs(), envelope, headers -> {
            headers.set(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder().encodeToString(
                    (access.userName() + ":" + access.password()).getBytes(StandardCharsets.UTF_8)));
            if (action != null) {
                headers.set("SOAPAction", action);
            }
        });
    }

    /** Legacy {@code AuthorizedBy}: the letters and digits of the Base64 PCC. */
    public static String authorizedBy(String pcc) {
        return Base64.getEncoder().encodeToString(pcc.getBytes(StandardCharsets.UTF_8)).replaceAll("[^a-zA-Z0-9]", "");
    }
}

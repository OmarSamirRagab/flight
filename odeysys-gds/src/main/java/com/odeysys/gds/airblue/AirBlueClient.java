package com.odeysys.gds.airblue;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * AirBlue's OTA web service (Zapways {@code OTAAPI.asmx}, SOAP 1.1, document style): port of the request header of
 * legacy {@code AirBlueRequestUtil} (EchoToken, Target and Version on the request, the agent in {@code POS}) and of
 * {@code AirBlueResponseUtil}, which called the service through the JAX-WS client built from {@code airblue.wsdl}.
 * Stateless: every call carries the agent. Requests, answers and the login are never logged.
 */
@Slf4j
@Component
class AirBlueClient {

    /** Both names reach the same service with their own credential, as legacy {@code AirBlueConnector}. */
    static final Set<String> SUPPLIERS = Set.of("airblue", "airblueksa");

    private static final String SERVICE_NS = "http://zapways.com/air/ota/2.0";
    private static final String OTA_NS = "http://www.opentravel.org/OTA/2003/05";
    /** Credential fields of legacy {@code SupplierConstant}. */
    private static final String TARGET = "target";
    private static final String VERSION = "version";
    private static final String ECHO_TOKEN = "echoToken";
    private static final String USER = "ERSPUserID";
    private static final String ID = "id";
    private static final String TYPE = "type";
    private static final List<String> FIELDS = List.of(TARGET, VERSION, ECHO_TOKEN, USER, ID, TYPE);

    private final AirBlueSoap soap;
    private final String url;

    /** @param url the service address of legacy's {@code airblue.wsdl} */
    AirBlueClient(AirBlueSoap soap, @Value("${odeysys.airblue.url:https://ota2.zapways.com/v2.0/OTAAPI.asmx}")
            String url) {
        this.soap = soap;
        this.url = url;
    }

    static boolean supports(String supplierName) {
        return supplierName != null && SUPPLIERS.contains(supplierName.trim().toLowerCase(Locale.ROOT));
    }

    /** Nothing was sent: the credential is not complete. The message is safe to show and to log. */
    static final class CredentialException extends RuntimeException {
        CredentialException(String message) {
            super(message, null, false, false);
        }
    }

    /**
     * Sends one request once.
     *
     * @param operation the service operation, e.g. "Cancel"
     * @param request   the OTA request element of the operation, e.g. "cancelRQ"
     * @param content   the request's elements after {@code POS}, in the OTA namespace with prefix {@code o}
     * @throws CredentialException when the credential lacks a field or its version is no number
     */
    SoapReply call(SupplierAccount account, String operation, String request, String content) {
        List<String> missing = FIELDS.stream()
                .filter(f -> account.credential(f).filter(v -> !v.isBlank()).isEmpty()).toList();
        BigDecimal version = missing.contains(VERSION) ? null : version(field(account, VERSION));
        if (!missing.isEmpty() || version == null) {
            log.error("[AirBlueClient] credential {} has no valid {}", account.credentialId(),
                    missing.isEmpty() ? List.of(VERSION) : missing);
            throw new CredentialException("The AirBlue credential is not complete.");
        }
        String envelope = "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body><z:"
                + operation + " xmlns:z=\"" + SERVICE_NS + "\"><o:" + request + " xmlns:o=\"" + OTA_NS
                + "\" EchoToken=\"" + SoapXml.escape(field(account, ECHO_TOKEN)) + "\" Target=\""
                + SoapXml.escape(field(account, TARGET)) + "\" Version=\"" + version.toPlainString() + "\">"
                + "<o:POS><o:Source ERSP_UserID=\"" + SoapXml.escape(field(account, USER)) + "\"><o:RequestorID ID=\""
                + SoapXml.escape(field(account, ID)) + "\" Type=\"" + SoapXml.escape(field(account, TYPE))
                + "\"/></o:Source></o:POS>" + content + "</o:" + request + "></z:" + operation
                + "></soap:Body></soap:Envelope>";
        return SoapReply.of(() -> soap.post(url, account.connectTimeoutMs(), account.readTimeoutMs(),
                SERVICE_NS + "/" + operation, envelope), null);
    }

    /** Legacy sent {@code BigDecimal.valueOf(Double.parseDouble(version))}. */
    private static BigDecimal version(String value) {
        try {
            return BigDecimal.valueOf(Double.parseDouble(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String field(SupplierAccount account, String name) {
        return account.credential(name).orElseThrow().trim();
    }
}

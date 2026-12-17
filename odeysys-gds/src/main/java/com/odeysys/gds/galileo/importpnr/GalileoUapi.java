package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.bookingdetails.client.CallFailure;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.galileo.GalileoSoap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** One Universal API call for a PNR import, sent once. Requests and answers hold passenger data and are never logged. */
@Slf4j
@Component
@RequiredArgsConstructor
class GalileoUapi {

    /** Credential field with the service name of {@code UniversalRecord...Req} and {@code Air...Req}. */
    static final String UNIVERSAL_RECORD = "UniversalRecordServiceType";
    static final String AIR = "ServiceType";

    private static final List<String> FIELDS =
            List.of("endpoint_URL", UNIVERSAL_RECORD, AIR, "userName", "password", "PCC", "targetBranch");

    private final GalileoSoap soap;

    sealed interface Reply {

        record Answer(Document document) implements Reply {}

        /** Galileo refused the request. */
        record Fault(String text) implements Reply {}

        /** Nothing readable came back. @param mayHaveRun false when Galileo certainly did not execute the request */
        record NoAnswer(String reason, boolean mayHaveRun) implements Reply {}
    }

    /** @return the names of the missing credential fields */
    static List<String> missing(SupplierAccount account) {
        return FIELDS.stream().filter(field -> account.credential(field).isEmpty()).toList();
    }

    /**
     * @param service {@link #UNIVERSAL_RECORD} or {@link #AIR}
     * @param request the request element; its prefixes are {@code univ}, {@code air} and {@code com}
     */
    Reply call(SupplierAccount account, String service, String request) {
        String name = field(account, service).trim();
        String url = field(account, "endpoint_URL").trim().replaceAll("/+$", "") + "/" + name;
        byte[] body;
        try {
            body = soap.post(new GalileoSoap.Access(url, field(account, "userName"), field(account, "password"),
                    account.connectTimeoutMs(), account.readTimeoutMs()), name, envelope(request));
        } catch (RestClientResponseException e) {
            // A SOAP fault comes with HTTP 500.
            body = e.getResponseBodyAsByteArray();
            if (GalileoSoap.parse(body).flatMap(GalileoSoap::fault).isEmpty()) {
                return noAnswer(e.getStatusCode().value(), e);
            }
        } catch (RestClientException e) {
            return noAnswer(0, e);
        }
        Optional<Document> document = GalileoSoap.parse(body);
        if (document.isEmpty()) {
            return new Reply.NoAnswer("unreadable answer", true);
        }
        Optional<String> fault = GalileoSoap.fault(document.get());
        // A refused change names the command that failed, which says more than the fault itself.
        return fault.<Reply>map(text -> new Reply.Fault(GalileoSoap.first(document.get(), "UniversalModifyCommandError")
                .map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty()).orElse(text)))
                .orElseGet(() -> new Reply.Answer(document.get()));
    }

    private static Reply noAnswer(int status, RestClientException e) {
        return new Reply.NoAnswer(status == 0 ? String.valueOf(e.getMessage()) : "HTTP " + status,
                !(CallFailure.classify(status, false, null, e) instanceof SupplierAnswer.Refused));
    }

    /** The attributes every request starts with. */
    static String caller(SupplierAccount account) {
        return "AuthorizedBy=\"" + GalileoSoap.authorizedBy(field(account, "PCC")) + "\" TargetBranch=\""
                + GalileoSoap.escape(field(account, "targetBranch")) + "\" TraceId=\"" + UUID.randomUUID() + "\"";
    }

    private static String envelope(String request) {
        return "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\""
                + " xmlns:univ=\"http://www.travelport.com/schema/universal_v44_0\""
                + " xmlns:air=\"http://www.travelport.com/schema/air_v44_0\""
                + " xmlns:com=\"http://www.travelport.com/schema/common_v44_0\"><soapenv:Header/><soapenv:Body>"
                + request + "</soapenv:Body></soapenv:Envelope>";
    }

    private static String field(SupplierAccount account, String name) {
        return account.credential(name).orElseThrow();
    }
}

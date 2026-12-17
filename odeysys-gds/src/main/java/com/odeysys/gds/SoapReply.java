package com.odeysys.gds;

import com.odeysys.common.bookingdetails.client.CallFailure;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.Optional;
import java.util.function.Supplier;

/** What came back for one SOAP request. */
public sealed interface SoapReply {

    record Answer(Document document) implements SoapReply {}

    /** The service refused the request. @param code the SOAP fault code, "" when it has none */
    record Fault(String code, String text) implements SoapReply {}

    /** Nothing readable came back. @param mayHaveRun false when the service certainly did not execute the request */
    record NoAnswer(String reason, boolean mayHaveRun) implements SoapReply {}

    /**
     * Sends the request once; a fault that comes with an HTTP error is read too.
     *
     * @param faultDetail the element of a fault that says more than its text, or null
     */
    static SoapReply of(Supplier<byte[]> call, String faultDetail) {
        byte[] body;
        try {
            body = call.get();
        } catch (RestClientResponseException e) {
            body = e.getResponseBodyAsByteArray();
            if (SoapXml.parse(body).flatMap(SoapXml::fault).isEmpty()) {
                return noAnswer(e.getStatusCode().value(), e);
            }
        } catch (RestClientException e) {
            return noAnswer(0, e);
        }
        Optional<Document> document = SoapXml.parse(body);
        if (document.isEmpty()) {
            return new NoAnswer("unreadable answer", true);
        }
        return SoapXml.fault(document.get()).<SoapReply>map(text -> new Fault(text(document.get(), "faultcode").orElse(""),
                        Optional.ofNullable(faultDetail).flatMap(name -> text(document.get(), name)).orElse(text)))
                .orElseGet(() -> new Answer(document.get()));
    }

    private static Optional<String> text(Document document, String element) {
        return SoapXml.first(document, element).map(Element::getTextContent).map(String::trim)
                .filter(text -> !text.isEmpty());
    }

    /** The message of an HTTP error repeats the body, so only its status is kept. */
    private static SoapReply noAnswer(int status, RestClientException e) {
        return new NoAnswer(status == 0 ? String.valueOf(e.getMessage()) : "HTTP " + status,
                !(CallFailure.classify(status, false, null, e) instanceof SupplierAnswer.Refused));
    }
}

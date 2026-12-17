package com.odeysys.gds.sabre;

import com.odeysys.gds.SoapReply;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.Optional;

import static com.odeysys.gds.SoapXml.first;

/**
 * What the {@code ApplicationResults} of a Sabre answer say. Services answer HTTP 200 also when they refused.
 *
 * @param complete  processed completely
 * @param message   the reason when not complete, null when Sabre gives none
 * @param certain   false when the request may have been executed although it is not complete
 */
record SabreStatus(boolean complete, String message, boolean certain) {

    static SabreStatus of(SoapReply reply) {
        return switch (reply) {
            case SoapReply.Answer answer -> of(answer.document());
            // "Client" faults refuse the message itself; a "Server" fault may come after the work was done.
            case SoapReply.Fault fault -> new SabreStatus(false, fault.text(), fault.code().contains("Client"));
            case SoapReply.NoAnswer none -> new SabreStatus(false, "Sabre did not answer", !none.mayHaveRun());
        };
    }

    static SabreStatus of(Document document) {
        Optional<Element> results = first(document, "ApplicationResults");
        if (results.isEmpty()) {
            return new SabreStatus(false, null, false);
        }
        String status = results.get().getAttribute("status");
        if ("Complete".equals(status)) {
            return new SabreStatus(true, null, true);
        }
        Optional<Element> problem = first(results.get(), "Error").or(() -> first(results.get(), "Warning"));
        String message = problem.flatMap(p -> first(p, "Message")).map(Element::getTextContent).map(String::trim)
                .filter(m -> !m.isEmpty()).orElse(null);
        boolean transport = problem.map(p -> "Transport".equalsIgnoreCase(p.getAttribute("type"))).orElse(true);
        return new SabreStatus(false, message, "NotProcessed".equals(status) && !transport);
    }
}

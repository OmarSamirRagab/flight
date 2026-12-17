package com.odeysys.gds.amadeus;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;

import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.escape;
import static com.odeysys.gds.SoapXml.first;

/** The PNR requests of legacy {@code AmadeusRequestUtil} and what a {@code PNR_Reply} says about itself. */
final class AmadeusPnrReply {

    static final String RETRIEVE = "PNR_Retrieve_action";
    static final String CANCEL = "PNR_cancel_action";

    /** Error categories that do not stop a request. */
    private static final List<String> NOT_ERRORS = List.of("WEC", "INF");

    private AmadeusPnrReply() {
    }

    /** Legacy {@code preparePNRRetrieveAfterTicketingRequest} / {@code getPNRRetrieveWithSessionStart}. */
    static String retrieve(String pnr) {
        return "<PNR_Retrieve><retrievalFacts><retrieve><type>2</type></retrieve><reservationOrProfileIdentifier>"
                + "<reservation><controlNumber>" + escape(pnr.trim()) + "</controlNumber></reservation>"
                + "</reservationOrProfileIdentifier></retrievalFacts></PNR_Retrieve>";
    }

    /** Legacy {@code preparePNRCancelRequest}: the whole itinerary, then end of transaction (option 10). */
    static String cancel(String pnr) {
        return "<PNR_Cancel><reservationInfo><reservation><controlNumber>" + escape(pnr.trim()) + "</controlNumber>"
                + "</reservation></reservationInfo><pnrActions><optionCode>10</optionCode></pnrActions>"
                + "<cancelElements><entryType>I</entryType></cancelElements></PNR_Cancel>";
    }

    /** The {@code PNR_Reply} of an answer. */
    static Optional<Element> reply(Document document) {
        return first(document, "PNR_Reply");
    }

    /** The record locator the reply is about. */
    static Optional<String> controlNumber(Element reply) {
        return children(reply, "pnrHeader").stream().findFirst().flatMap(h -> first(h, "reservationInfo"))
                .flatMap(i -> first(i, "controlNumber")).map(Element::getTextContent).map(String::trim)
                .filter(n -> !n.isEmpty());
    }

    static boolean isPnr(Element reply, String pnr) {
        return controlNumber(reply).map(n -> n.equalsIgnoreCase(pnr.trim())).orElse(false);
    }

    /** The first error of the reply as a whole (not a warning), with its text or code; empty when it has none. */
    static Optional<String> error(Element reply) {
        return children(reply, "generalErrorInfo").stream().filter(AmadeusPnrReply::isError).findFirst()
                .map(AmadeusPnrReply::message);
    }

    private static boolean isError(Element info) {
        return first(info, "errorCategory").map(c -> !NOT_ERRORS.contains(c.getTextContent().trim())).orElse(true);
    }

    private static String message(Element info) {
        return first(info, "errorWarningDescription").flatMap(d -> first(d, "freeText"))
                .map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty())
                .or(() -> first(info, "errorCode").map(c -> "Amadeus error " + c.getTextContent().trim()))
                .orElse("Amadeus error");
    }

    /** The data elements (remarks, SSRs, ticketing elements ...) of the PNR. */
    static List<Element> dataElements(Element reply) {
        return children(reply, "dataElementsMaster").stream().flatMap(m -> children(m, "dataElementsIndiv").stream())
                .toList();
    }

    /** {@code elementManagementData/segmentName} of a data element: "TK", "SSR", "RM", "OP" ... */
    static String segmentName(Element element) {
        return first(element, "elementManagementData").flatMap(d -> first(d, "segmentName"))
                .map(Element::getTextContent).map(String::trim).orElse("");
    }

    /** The air segments of the itinerary. */
    static List<Element> itinerary(Element reply) {
        return children(reply, "originDestinationDetails").stream()
                .flatMap(d -> children(d, "itineraryInfo").stream()).toList();
    }

    static Optional<String> text(Element parent, String name) {
        return first(parent, name).map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty());
    }
}

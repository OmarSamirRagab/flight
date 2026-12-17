package com.odeysys.gds.sabre;

import static com.odeysys.gds.SoapXml.escape;

/** Requests several Sabre flows send, from legacy {@code SabreRequestUtil}. */
final class SabreRequests {

    static final String GET_RESERVATION = "GetReservation_Action";
    static final String END_TRANSACTION = "EndTransaction_Action";

    private static final String RECEIVED_FROM = "ODEYSYS";

    private SabreRequests() {
    }

    /** Opens the PNR in the session and reads it with its stored price quotes. */
    static String getReservation(String pnr) {
        return "<GetReservationRQ Version=\"1.19.0\" xmlns=\"http://webservices.sabre.com/pnrbuilder/v1_19\"><Locator>"
                + escape(pnr.trim()) + "</Locator><RequestType>Stateful</RequestType>"
                + "<ReturnOptions PriceQuoteServiceVersion=\"3.2.0\"><SubjectAreas><SubjectArea>ACTIVE</SubjectArea>"
                + "<SubjectArea>PRICE_QUOTE</SubjectArea></SubjectAreas><ViewName>Full</ViewName>"
                + "<ResponseFormat>STL</ResponseFormat></ReturnOptions></GetReservationRQ>";
    }

    /** Keeps the changes of the session; without it Sabre forgets them when the session ends. */
    static String endTransaction() {
        return "<ns:EndTransactionRQ Version=\"2.0.1\"><ns:EndTransaction Ind=\"true\"/><ns:Source ReceivedFrom=\""
                + RECEIVED_FROM + "\"/></ns:EndTransactionRQ>";
    }
}

package com.odeysys.gds.amadeus;

import com.odeysys.common.flight.model.SupplierAccount;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stands in for Amadeus: answers the prepared texts in order, keeps the requests and their SOAPActions, hands out a
 * session on a start call and checks the sequence numbers of the calls in series.
 */
class AmadeusServer extends AmadeusSoap {

    static final String TOKEN = "SECRET-TOKEN-1";
    static final String SESSION = "00SESSION01";
    static final SupplierAccount ACCOUNT = account(Map.of());
    private static final Pattern SEQUENCE = Pattern.compile("<awsse:SequenceNumber>(\\d+)</awsse:SequenceNumber>");

    final List<String> requests = new ArrayList<>();
    final List<String> actions = new ArrayList<>();
    final List<Object> answers = new ArrayList<>();
    int opened;
    int closed;
    private int sequence;

    static SupplierAccount account(Map<String, String> changes) {
        Map<String, String> fields = new HashMap<>(Map.of("endpoint_URL", "https://amadeus.example", "WSAP", "1ASIWTEST",
                "office_id", "CAIEG2100", "userId", "WSAGENT", "password", "hidden&1", "SUPPLIER_CURRENCY", "EGP"));
        for (String service : List.of("PNR_Retrieve", "PNR_cancel", "Security_Signout", "Fare_PricePNRWithBookingClass",
                "Fare_InformativePricingWithoutPNR",
                "Ticket_Display_TST", "Ticket_Delete_TST", "CreateTSTFromPricing", "PNR_AddMultiElements",
                "DocIssuance_IssueTicket")) {
            fields.put(service + "_action", "http://webservices.amadeus.com/" + service);
        }
        fields.putAll(changes);
        return new SupplierAccount(3, "Amadeus", 1, 77, "AMA", "EGP", 0, 1, 1, fields);
    }

    @Override
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String action, String envelope) {
        if (!url.equals("https://amadeus.example/1ASIWTEST")) {
            throw new AssertionError("wrong endpoint " + url);
        }
        boolean start = envelope.contains("TransactionStatusCode=\"Start\"");
        boolean series = envelope.contains("TransactionStatusCode=\"InSeries\"");
        boolean end = envelope.contains("TransactionStatusCode=\"End\"");
        if (start) {
            if (opened > closed) {
                throw new AssertionError("a second session before the first was signed out");
            }
            opened++;
            sequence = 1;
        } else if (series || end) {
            if (!envelope.contains(TOKEN) || opened == closed) {
                throw new AssertionError("a call in series without an open session");
            }
            Matcher matcher = SEQUENCE.matcher(envelope);
            if (!matcher.find() || Integer.parseInt(matcher.group(1)) != ++sequence) {
                throw new AssertionError("wrong sequence number, expected " + sequence);
            }
            if (end) {
                closed++;
                return envelope(header("End"), "<Security_SignOutReply><processStatus><statusCode>P</statusCode>"
                        + "</processStatus></Security_SignOutReply>").getBytes(StandardCharsets.UTF_8);
            }
        } else if (!envelope.contains("<oas:UsernameToken")) {
            throw new AssertionError("a stateless call without the login");
        }
        requests.add(envelope);
        actions.add(action);
        Object answer = answers.removeFirst();
        if (answer instanceof RuntimeException e) {
            throw e;
        }
        String text = (String) answer;
        if (start || series) {
            text = text.replace("<S:Header/>", header("InSeries"));
        }
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private String header(String status) {
        return "<S:Header><awsse:Session TransactionStatusCode=\"" + status + "\" xmlns:awsse=\""
                + "http://xml.amadeus.com/2010/06/Session_v3\"><awsse:SessionId>" + SESSION + "</awsse:SessionId>"
                + "<awsse:SequenceNumber>" + sequence + "</awsse:SequenceNumber><awsse:SecurityToken>" + TOKEN
                + "</awsse:SecurityToken></awsse:Session></S:Header>";
    }

    void reset(Object... prepared) {
        requests.clear();
        actions.clear();
        answers.clear();
        answers.addAll(List.of(prepared));
        opened = 0;
        closed = 0;
    }

    /** An answer; in a session its empty header gets the session's. */
    static String envelope(String body) {
        return envelope("<S:Header/>", body);
    }

    private static String envelope(String header, String body) {
        return "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\">" + header + "<S:Body>" + body
                + "</S:Body></S:Envelope>";
    }

    static String fault(String code, String text) {
        return envelope("<S:Fault><faultcode>" + code + "</faultcode><faultstring>" + text
                + "</faultstring></S:Fault>");
    }

    static String resource(String name) {
        try (InputStream in = AmadeusServer.class.getResourceAsStream("/amadeus/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

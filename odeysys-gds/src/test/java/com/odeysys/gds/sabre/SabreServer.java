package com.odeysys.gds.sabre;

import com.odeysys.common.flight.model.SupplierAccount;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Stands in for Sabre: hands out one session, answers the prepared texts in order and keeps the requests. */
class SabreServer extends SabreSoap {

    static final String TOKEN = "Shared/IDL:SECRET-TOKEN";
    static final SupplierAccount ACCOUNT = account(Map.of());

    /** Requests between the opening and the closing of the session. */
    final List<String> requests = new ArrayList<>();
    final List<Object> answers = new ArrayList<>();
    int opened;
    int closed;

    static SupplierAccount account(Map<String, String> changes) {
        Map<String, String> fields = new HashMap<>(Map.of("soap_endpoint_URL", "https://sabre.example/ws", "IPCC", "A1B2",
                "Domain", "DEFAULT", "plain_username", "agent", "plain_password", "hidden&1", "LNIATA", "L1",
                "ticket_country_iata_code", "EG", "display_name", "Sab"));
        for (String service : List.of("SessionCreate", "SessionClose", "GetReservation", "CancelPNR", "EndTransaction",
                "AirPrice", "DeletePriceQuote", "EnhancedAirBook", "Add_Remark", "ARUNK", "AirTicket")) {
            fields.put(service + "_Action", service + "LLSRQ");
        }
        fields.putAll(changes);
        return new SupplierAccount(2, "Sabre", 1, 55, "SAB", "USD", 0, 1, 1, fields);
    }

    @Override
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String envelope) {
        if (envelope.contains("<SessionCreateRQ>")) {
            opened++;
            return ("<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Header><w:Security xmlns:w=\""
                    + "http://schemas.xmlsoap.org/ws/2002/12/secext\"><w:BinarySecurityToken>" + TOKEN
                    + "</w:BinarySecurityToken></w:Security></S:Header><S:Body/></S:Envelope>").getBytes();
        }
        if (!envelope.contains(TOKEN)) {
            throw new AssertionError("a call without the session token");
        }
        if (envelope.contains("<SessionCloseRQ>")) {
            closed++;
            return envelope("<SessionCloseRS/>").getBytes();
        }
        if (closed > 0 && closed >= opened) {
            throw new AssertionError("a call after the session was closed");
        }
        requests.add(envelope);
        Object answer = answers.removeFirst();
        if (answer instanceof RuntimeException e) {
            throw e;
        }
        return ((String) answer).getBytes(StandardCharsets.UTF_8);
    }

    void reset(Object... prepared) {
        requests.clear();
        answers.clear();
        answers.addAll(List.of(prepared));
        opened = 0;
        closed = 0;
    }

    static String envelope(String body) {
        return "<S:Envelope xmlns:S=\"http://schemas.xmlsoap.org/soap/envelope/\"><S:Body>" + body
                + "</S:Body></S:Envelope>";
    }

    static String fault(String code, String text) {
        return envelope("<S:Fault><faultcode>" + code + "</faultcode><faultstring>" + text
                + "</faultstring></S:Fault>");
    }

    static String done(String service) {
        return result(service, "Complete", "<s:Success/>");
    }

    static String refused(String service, String message) {
        return result(service, "NotProcessed", "<s:Error type=\"BusinessLogic\"><s:SystemSpecificResults><s:Message "
                + "code=\"E\">" + message + "</s:Message></s:SystemSpecificResults></s:Error>");
    }

    static String result(String service, String status, String content) {
        return envelope("<" + service + "><s:ApplicationResults xmlns:s=\"http://services.sabre.com/STL/v01\" status=\""
                + status + "\">" + content + "</s:ApplicationResults></" + service + ">");
    }

    static String resource(String name) {
        try (InputStream in = SabreServer.class.getResourceAsStream("/sabre/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

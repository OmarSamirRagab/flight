package com.odeysys.gds.airblue;

import com.odeysys.common.flight.model.SupplierAccount;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Stands in for AirBlue: answers the prepared texts in order and keeps the requests and their SOAPActions. */
class AirBlueServer extends AirBlueSoap {

    static final String URL = "https://airblue.example/OTAAPI.asmx";
    static final SupplierAccount ACCOUNT = account("AirBlue", Map.of());

    final List<String> requests = new ArrayList<>();
    final List<String> actions = new ArrayList<>();
    final List<Object> answers = new ArrayList<>();

    static SupplierAccount account(String supplier, Map<String, String> changes) {
        Map<String, String> fields = new HashMap<>(Map.of("target", "Test", "version", "2", "echoToken", "ECHO-1",
                "ERSPUserID", "SECRET-USER&1", "id", "AGENT-ID", "type", "29"));
        fields.putAll(changes);
        return new SupplierAccount(4, supplier, 2, 88, "PA", "PKR", 0, 1, 1, fields);
    }

    @Override
    byte[] post(String url, int connectTimeoutMs, int readTimeoutMs, String action, String envelope) {
        if (!url.equals(URL)) {
            throw new AssertionError("wrong endpoint " + url);
        }
        requests.add(envelope);
        actions.add(action);
        Object answer = answers.removeFirst();
        if (answer instanceof RuntimeException e) {
            throw e;
        }
        return ((String) answer).getBytes(StandardCharsets.UTF_8);
    }

    void reset(Object... prepared) {
        requests.clear();
        actions.clear();
        answers.clear();
        answers.addAll(List.of(prepared));
    }

    static String envelope(String body) {
        return "<soap:Envelope xmlns:soap=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap:Body>" + body
                + "</soap:Body></soap:Envelope>";
    }

    static String fault(String code, String text) {
        return envelope("<soap:Fault><faultcode>" + code + "</faultcode><faultstring>" + text
                + "</faultstring></soap:Fault>");
    }

    /** A {@code CancelResponse}; @param inside the result's elements */
    static String cancelled(String status, String inside) {
        return envelope("<CancelResponse xmlns=\"http://zapways.com/air/ota/2.0\"><CancelResult xmlns=\""
                + "http://www.opentravel.org/OTA/2003/05\" Version=\"2\" Status=\"" + status + "\">" + inside
                + "</CancelResult></CancelResponse>");
    }
}

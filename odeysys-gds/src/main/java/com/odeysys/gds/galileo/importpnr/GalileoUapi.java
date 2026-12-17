package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import com.odeysys.gds.galileo.GalileoSoap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/** One Universal API call for a PNR import, sent once. Requests and answers hold passenger data and are never logged. */
@Component
@RequiredArgsConstructor
class GalileoUapi {

    /** Credential field with the service name of {@code UniversalRecord...Req} and {@code Air...Req}. */
    static final String UNIVERSAL_RECORD = "UniversalRecordServiceType";
    static final String AIR = "ServiceType";

    private static final List<String> FIELDS =
            List.of("endpoint_URL", UNIVERSAL_RECORD, AIR, "userName", "password", "PCC", "targetBranch");

    private final GalileoSoap soap;

    /** @return the names of the missing credential fields */
    static List<String> missing(SupplierAccount account) {
        return FIELDS.stream().filter(field -> account.credential(field).isEmpty()).toList();
    }

    /**
     * @param service {@link #UNIVERSAL_RECORD} or {@link #AIR}
     * @param request the request element; its prefixes are {@code univ}, {@code air} and {@code com}
     */
    SoapReply call(SupplierAccount account, String service, String request) {
        String name = field(account, service).trim();
        String url = field(account, "endpoint_URL").trim().replaceAll("/+$", "") + "/" + name;
        // A refused change names the command that failed, which says more than the fault itself.
        return SoapReply.of(() -> soap.post(new GalileoSoap.Access(url, field(account, "userName"),
                field(account, "password"), account.connectTimeoutMs(), account.readTimeoutMs()), name,
                envelope(request)), "UniversalModifyCommandError");
    }

    /** The attributes every request starts with. */
    static String caller(SupplierAccount account) {
        return "AuthorizedBy=\"" + GalileoSoap.authorizedBy(field(account, "PCC")) + "\" TargetBranch=\""
                + SoapXml.escape(field(account, "targetBranch")) + "\" TraceId=\"" + UUID.randomUUID() + "\"";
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

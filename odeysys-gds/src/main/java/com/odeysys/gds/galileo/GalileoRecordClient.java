package com.odeysys.gds.galileo;

import com.odeysys.common.bookingdetails.client.CallFailure;
import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The booking record of a Galileo PNR: reads its time limits and cancels it. Port of legacy
 * {@code GalileoWSUtil.syncPNRRetrieveResponse} and {@code releaseHoldPNRResponse}. Serves the supplier "Galileo".
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GalileoRecordClient implements SupplierRecordConnector {

    static final String GALILEO = "Galileo";
    private static final String FARES_CANCELLED = "ITIN CHANGE - FILED FARES CANCELLED";
    private static final String UNIVERSAL_NS = "http://www.travelport.com/schema/universal_v44_0";
    private static final String COMMON_NS = "http://www.travelport.com/schema/common_v44_0";

    private static final List<String> FIELDS =
            List.of("endpoint_URL", "UniversalRecordServiceType", "userName", "password", "PCC", "targetBranch");

    private final GalileoSoap soap;

    @Override
    public boolean supports(String supplierName) {
        return GALILEO.equalsIgnoreCase(supplierName);
    }

    /** The time limits of a PNR; empty when Galileo did not answer with the record. */
    @Override
    public Optional<TimeLimitResponse> timeLimit(SupplierAccount account, String pnr) {
        if (!complete(account)) {
            return Optional.empty();
        }
        String request = "<univ:UniversalRecordImportReq " + caller(account) + " ProviderCode=\"1G\" "
                + "ProviderLocatorCode=\"" + GalileoSoap.escape(pnr) + "\">"
                + "<com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/></univ:UniversalRecordImportReq>";
        try {
            Optional<Document> answer = GalileoSoap.parse(call(account, request));
            Optional<String> fault = answer.flatMap(GalileoSoap::fault);
            if (fault.isPresent()) {
                log.warn("[GalileoRecordClient][timeLimit] pnr={} {}", pnr, fault.get());
                return Optional.empty();
            }
            return answer.flatMap(document -> GalileoSoap.first(document, "UniversalRecord"))
                    .map(GalileoRecordClient::limits);
        } catch (RestClientException e) {
            log.warn("[GalileoRecordClient][timeLimit] pnr={} not read: {}", pnr, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * The ticketing times of the last flight that has a fare (legacy overwrote them flight by flight) and every
     * general remark, one per line.
     */
    static TimeLimitResponse limits(Element universalRecord) {
        String latest = null;
        String last = null;
        Optional<Element> reservation = GalileoSoap.first(universalRecord, "AirReservation");
        if (reservation.isPresent()) {
            List<Element> fares = GalileoSoap.children(reservation.get(), "AirPricingInfo");
            for (Element flight : GalileoSoap.children(reservation.get(), "AirSegment")) {
                Optional<Element> fare = fares.stream().filter(f -> GalileoSoap.children(f, "BookingInfo").stream()
                        .anyMatch(b -> b.getAttribute("SegmentRef").equals(flight.getAttribute("Key")))).findFirst();
                if (fare.isPresent()) {
                    latest = time(fare.get().getAttribute("LatestTicketingTime"));
                    last = time(fare.get().getAttribute("TrueLastDateToTicket"));
                }
            }
        }
        String remarks = GalileoSoap.children(universalRecord, "GeneralRemark").stream()
                .map(remark -> GalileoSoap.first(remark, "RemarkData").map(Element::getTextContent).orElse(null))
                .filter(Objects::nonNull).collect(Collectors.joining("\n"));
        return new TimeLimitResponse(latest, last, remarks);
    }

    /** "2026-12-20T23:59:00.000+02:00" becomes "2026-12-20 23:59:00"; null when missing. */
    private static String time(String value) {
        return value.length() < 19 ? null : value.substring(0, 10) + " " + value.substring(11, 19);
    }

    /** Galileo cancels by the universal record locator; without one nothing is sent. */
    @Override
    public SupplierAnswer release(SupplierAccount account, String supplierPnr, String recordLocator) {
        if (recordLocator == null || recordLocator.isBlank()) {
            log.warn("[GalileoRecordClient][release] pnr={} has no universal record locator", supplierPnr);
            return new SupplierAnswer.Refused(null);
        }
        return release(account, recordLocator);
    }

    /**
     * Cancels the record. Sent once.
     *
     * @return {@link SupplierAnswer.Voided} without tickets when the PNR was released
     */
    public SupplierAnswer release(SupplierAccount account, String universalRecordLocator) {
        if (!complete(account)) {
            return new SupplierAnswer.Refused(null);
        }
        String request = "<univ:UniversalRecordCancelReq " + caller(account) + " UniversalRecordLocatorCode=\""
                + GalileoSoap.escape(universalRecordLocator) + "\" Version=\"1\">"
                + "<com:BillingPointOfSaleInfo OriginApplication=\"UAPI\"/></univ:UniversalRecordCancelReq>";
        try {
            return released(GalileoSoap.parse(call(account, request)));
        } catch (RestClientResponseException e) {
            Optional<String> fault = GalileoSoap.parse(e.getResponseBodyAsByteArray()).flatMap(GalileoSoap::fault);
            return CallFailure.classify(e.getStatusCode().value(), fault.isPresent(), fault.orElse(null), e);
        } catch (RestClientException e) {
            return CallFailure.classify(0, false, e.getMessage(), e);
        }
    }

    static SupplierAnswer released(Optional<Document> answer) {
        if (answer.isEmpty()) {
            return new SupplierAnswer.Unknown("unreadable answer");
        }
        Optional<String> fault = GalileoSoap.fault(answer.get());
        if (fault.isPresent()) {
            return new SupplierAnswer.Refused(fault.get());
        }
        Optional<Element> status = GalileoSoap.first(answer.get(), "ProviderReservationStatus");
        if (status.isPresent() && "true".equalsIgnoreCase(status.get().getAttribute("Cancelled"))) {
            return new SupplierAnswer.Voided(List.of());
        }
        Optional<String> info = status.flatMap(s -> GalileoSoap.first(s, "CancelInfo")).map(Element::getTextContent)
                .map(String::trim);
        if (info.isEmpty()) {
            return new SupplierAnswer.Unknown("no reservation status");
        }
        return FARES_CANCELLED.equalsIgnoreCase(info.get()) ? new SupplierAnswer.Voided(List.of())
                : new SupplierAnswer.Refused(info.get());
    }

    private static String caller(SupplierAccount account) {
        return "AuthorizedBy=\"" + GalileoSoap.authorizedBy(field(account, "PCC")) + "\" TargetBranch=\""
                + GalileoSoap.escape(field(account, "targetBranch")) + "\" TraceId=\"" + UUID.randomUUID() + "\"";
    }

    private byte[] call(SupplierAccount account, String request) {
        String service = field(account, "UniversalRecordServiceType").trim();
        String url = field(account, "endpoint_URL").trim().replaceAll("/+$", "") + "/" + service;
        return soap.post(new GalileoSoap.Access(url, field(account, "userName"), field(account, "password"),
                        account.connectTimeoutMs(), account.readTimeoutMs()), service,
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:univ=\""
                        + UNIVERSAL_NS + "\" xmlns:com=\"" + COMMON_NS + "\"><soapenv:Header/><soapenv:Body>" + request
                        + "</soapenv:Body></soapenv:Envelope>");
    }

    private static boolean complete(SupplierAccount account) {
        List<String> missing = FIELDS.stream().filter(field -> account.credential(field).isEmpty()).toList();
        if (!missing.isEmpty()) {
            log.error("[GalileoRecordClient][complete] credential {} has no {}", account.credentialId(), missing);
        }
        return missing.isEmpty();
    }

    private static String field(SupplierAccount account, String name) {
        return account.credential(name).orElseThrow();
    }
}

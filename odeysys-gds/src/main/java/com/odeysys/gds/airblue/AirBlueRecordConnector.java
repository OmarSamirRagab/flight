package com.odeysys.gds.airblue;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.odeysys.gds.SoapXml.first;

/**
 * The booking record of an AirBlue or AirBlueKSA PNR: its release, port of legacy
 * {@code AirBlueWSUtil.releaseHoldPNRResponse} and {@code AirBlueParseUtil.parsePNRCancelResponseXml}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AirBlueRecordConnector implements SupplierRecordConnector {

    /** Statuses that say the PNR was not cancelled. */
    private static final Set<String> NOT_CANCELLED = Set.of("Unsuccessful", "RequestDenied", "Ignored",
            "Unchanged");

    private final AirBlueClient client;

    @Override
    public boolean supports(String supplierName) {
        return AirBlueClient.supports(supplierName);
    }

    /** Legacy asked only Amadeus, Galileo and Sabre for a time limit; AirBlue's stays empty, without a call. */
    @Override
    public Optional<TimeLimitResponse> timeLimit(SupplierAccount account, String supplierPnr) {
        return Optional.empty();
    }

    /**
     * Cancels the PNR (OTA {@code Cancel} with its record locator, as legacy). Released only when AirBlue answers
     * "Cancelled" without errors; a clear refusal is a refusal, anything else unknown. AirBlue needs no record locator
     * besides the PNR.
     */
    @Override
    public SupplierAnswer release(SupplierAccount account, String supplierPnr, String recordLocator) {
        if (supplierPnr == null || supplierPnr.isBlank()) {
            return new SupplierAnswer.Refused(null);
        }
        SoapReply reply;
        try {
            reply = client.call(account, "Cancel", "cancelRQ", "<o:UniqueID ID=\""
                    + SoapXml.escape(supplierPnr.trim()) + "\"/>");
        } catch (AirBlueClient.CredentialException e) {
            return new SupplierAnswer.Refused(e.getMessage());
        }
        return switch (reply) {
            case SoapReply.Answer answer -> released(answer, supplierPnr);
            case SoapReply.Fault fault -> new SupplierAnswer.Refused(fault.text());
            case SoapReply.NoAnswer none -> none.mayHaveRun() ? new SupplierAnswer.Unknown(none.reason())
                    : new SupplierAnswer.Refused(null);
        };
    }

    private static SupplierAnswer released(SoapReply.Answer answer, String pnr) {
        Optional<Element> result = first(answer.document(), "CancelResult");
        if (result.isEmpty()) {
            return new SupplierAnswer.Unknown("answer without CancelResult");
        }
        String status = result.get().getAttribute("Status").trim();
        List<Element> errors = SoapXml.all(result.get(), "Error");
        if (errors.isEmpty() && status.equalsIgnoreCase("Cancelled")) {
            return new SupplierAnswer.Voided(List.of());
        }
        if (!errors.isEmpty() && !status.equalsIgnoreCase("Cancelled")
                || NOT_CANCELLED.stream().anyMatch(status::equalsIgnoreCase)) {
            String message = errors.stream().map(AirBlueRecordConnector::text).filter(t -> !t.isEmpty()).findFirst()
                    .orElse(null);
            log.warn("[AirBlueRecordConnector][release] pnr={} refused: {} {}", pnr, status, message);
            return new SupplierAnswer.Refused(message);
        }
        return new SupplierAnswer.Unknown("status " + (status.isEmpty() ? "missing" : status)
                + (errors.isEmpty() ? "" : " with errors"));
    }

    private static String text(Element error) {
        String shortText = error.getAttribute("ShortText").trim();
        return shortText.isEmpty() ? error.getTextContent().trim() : shortText;
    }
}

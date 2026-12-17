package com.odeysys.gds.sabre;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.connector.SupplierRecordConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.gds.SoapReply;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.List;
import java.util.Optional;

import static com.odeysys.gds.SoapXml.all;
import static com.odeysys.gds.SoapXml.children;
import static com.odeysys.gds.SoapXml.first;
import static com.odeysys.gds.sabre.SabreRequests.END_TRANSACTION;
import static com.odeysys.gds.sabre.SabreRequests.GET_RESERVATION;

/**
 * The booking record of a Sabre PNR: reads its time limit and cancels it. Port of legacy
 * {@code SabreWSUtil.syncPNRRetrieveResponse} and {@code releaseHoldPNRResponse}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SabreRecordConnector implements SupplierRecordConnector {

    static final String CANCEL = "CancelPNR_Action";
    /** The airline's "advise ticketing by" message. */
    private static final String ADVISE_TICKETING = "ADTK";

    private final SabreClient client;

    @Override
    public boolean supports(String supplierName) {
        return SabreClient.SUPPLIER.equalsIgnoreCase(supplierName);
    }

    /** Sabre has no ticketing times of its own: only the airline's message, as legacy. */
    @Override
    public Optional<TimeLimitResponse> timeLimit(SupplierAccount account, String supplierPnr) {
        if (supplierPnr == null || supplierPnr.isBlank()) {
            return Optional.empty();
        }
        try (SabreClient.Session session = client.open(account, GET_RESERVATION)) {
            return switch (session.call(GET_RESERVATION, SabreRequests.getReservation(supplierPnr))) {
                case SoapReply.Answer answer -> first(answer.document(), "Reservation").isEmpty() ? Optional.empty()
                        : Optional.of(new TimeLimitResponse(null, null, vendorTimeLimit(answer.document())));
                case SoapReply.Fault fault -> {
                    log.warn("[SabreRecordConnector][timeLimit] pnr={} {}", supplierPnr, fault.text());
                    yield Optional.empty();
                }
                case SoapReply.NoAnswer none -> {
                    log.warn("[SabreRecordConnector][timeLimit] pnr={} not read: {}", supplierPnr, none.reason());
                    yield Optional.empty();
                }
            };
        } catch (SabreClient.SessionException e) {
            return Optional.empty();
        }
    }

    /** Legacy took the first service request of the PNR, which need not be the time limit. */
    private static String vendorTimeLimit(Document document) {
        List<String> texts = all(document, "OpenReservationElement").stream()
                .flatMap(e -> children(e, "ServiceRequest").stream()).flatMap(r -> children(r, "FullText").stream())
                .map(Element::getTextContent).map(String::trim).filter(t -> !t.isEmpty()).toList();
        return texts.stream().filter(t -> t.contains(ADVISE_TICKETING)).findFirst()
                .or(() -> texts.stream().findFirst()).orElse(null);
    }

    /**
     * Cancels every segment and ends the transaction. Until the end transaction nothing is kept, so a problem before it
     * is a refusal; only the end transaction itself can leave the outcome open. Sabre needs no record locator besides
     * the PNR.
     */
    @Override
    public SupplierAnswer release(SupplierAccount account, String supplierPnr, String recordLocator) {
        if (supplierPnr == null || supplierPnr.isBlank()) {
            return new SupplierAnswer.Refused(null);
        }
        try (SabreClient.Session session = client.open(account, GET_RESERVATION, CANCEL, END_TRANSACTION)) {
            SoapReply read = session.call(GET_RESERVATION, SabreRequests.getReservation(supplierPnr));
            if (!(read instanceof SoapReply.Answer answer) || !isPnr(answer.document(), supplierPnr)) {
                return new SupplierAnswer.Refused(read instanceof SoapReply.Fault fault ? fault.text() : null);
            }
            SabreStatus cancelled = SabreStatus.of(session.call(CANCEL, "<ns:OTA_CancelRQ NumResponses=\"1\" "
                    + "ReturnHostCommand=\"false\" Version=\"2.0.2\"><ns:Segment Type=\"entire\"/></ns:OTA_CancelRQ>"));
            if (!cancelled.complete()) {
                return new SupplierAnswer.Refused(cancelled.message());
            }
            SabreStatus ended = SabreStatus.of(session.call(END_TRANSACTION, SabreRequests.endTransaction()));
            if (ended.complete()) {
                return new SupplierAnswer.Voided(List.of());
            }
            return ended.certain() ? new SupplierAnswer.Refused(ended.message())
                    : new SupplierAnswer.Unknown("end transaction: " + ended.message());
        } catch (SabreClient.SessionException e) {
            return new SupplierAnswer.Refused(e.getMessage());
        }
    }

    /** Only the PNR that was asked for may be cancelled. */
    private static boolean isPnr(Document document, String pnr) {
        return first(document, "BookingDetails").flatMap(d -> children(d, "RecordLocator").stream().findFirst())
                .map(l -> l.getTextContent().trim().equalsIgnoreCase(pnr.trim())).orElse(false);
    }
}

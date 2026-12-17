package com.odeysys.gds.sabre;

import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapReply;
import com.odeysys.gds.SoapXml;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static com.odeysys.gds.sabre.SabreRequests.GET_RESERVATION;

/**
 * Import PNR of the supplier "Sabre": port of legacy {@code SabreConnector.getImportPNRRetrieveResult} and
 * {@code getPricingOfSelectedSegmentAfterImportPNR} and {@code issueTicketForSelectedSegmentAfterImportPNR}. Off by default: paying an imported PNR issues real tickets.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "odeysys.gds.import.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SabreImportPnrConnector implements ImportPnrConnector {

    static final String MSG_NO_RESPONSE = "Sabre did not answer with this PNR, please try again.";
    static final String MSG_PRICING_NO_RESPONSE = "The fare could not be checked with Sabre, please try again.";
    static final String MSG_CHANGED = "The PNR was changed after it was read. Please import it again.";
    private static final String AIR_PRICE = "AirPrice_Action";

    private final SabreClient client;
    private final SabrePnrTicketing ticketing;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(String supplierName) {
        return SabreClient.SUPPLIER.equalsIgnoreCase(supplierName);
    }

    @Override
    public Retrieval retrieve(SupplierAccount account, String pnr) {
        try (SabreClient.Session session = client.open(account, GET_RESERVATION)) {
            return switch (session.call(GET_RESERVATION, SabreRequests.getReservation(pnr))) {
                case SoapReply.Fault fault -> new Retrieval.Failed(fault.text());
                case SoapReply.NoAnswer none -> {
                    log.warn("[SabreImportPnrConnector][retrieve] pnr={} not read: {}", pnr, none.reason());
                    yield new Retrieval.Failed(MSG_NO_RESPONSE);
                }
                case SoapReply.Answer answer -> read(answer.document(), pnr);
            };
        } catch (SabreClient.SessionException e) {
            return new Retrieval.Failed(e.getMessage());
        }
    }

    private Retrieval read(Document document, String pnr) {
        try {
            Optional<SabrePnr> record = SabrePnrReader.read(document);
            if (record.isEmpty()) {
                return new Retrieval.Failed(SoapXml.first(document, "Error").flatMap(e -> SoapXml.first(e, "Message"))
                        .map(Element::getTextContent).map(String::trim).filter(m -> !m.isEmpty())
                        .orElse(MSG_NO_RESPONSE));
            }
            return new Retrieval.Found(SabrePnrReader.imported(document, record.get(), pnr,
                    jsonMapper.writeValueAsString(record.get())));
        } catch (RuntimeException e) {
            log.error("[SabreImportPnrConnector][read] pnr={} unreadable", pnr, e);
            return new Retrieval.Failed(null);
        }
    }

    /** The session only quotes: it ends without an end transaction, so the PNR keeps its own price quotes. */
    @Override
    public Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request) {
        if (account.currency() == null) {
            log.error("[SabreImportPnrConnector][price] credential {} has no currency", account.credentialId());
            return new Pricing.Failed(MSG_PRICING_NO_RESPONSE);
        }
        SabrePnr record = jsonMapper.readValue(pnr.state(), SabrePnr.class);
        try (SabreClient.Session session = client.open(account, GET_RESERVATION, AIR_PRICE)) {
            SoapReply opened = session.call(GET_RESERVATION, SabreRequests.getReservation(record.locator()));
            if (!(opened instanceof SoapReply.Answer open)) {
                return new Pricing.Failed(opened instanceof SoapReply.Fault fault ? fault.text()
                        : MSG_PRICING_NO_RESPONSE);
            }
            if (SabrePnrReader.read(open.document()).filter(now -> now.sameAs(record)).isEmpty()) {
                return new Pricing.Failed(MSG_CHANGED);
            }
            SoapReply reply = session.call(AIR_PRICE, SabrePnrPricing.request(record));
            SabreStatus status = SabreStatus.of(reply);
            if (!status.complete() || !(reply instanceof SoapReply.Answer answer)) {
                log.warn("[SabreImportPnrConnector][price] {} not priced: {}", record, status.message());
                return new Pricing.Failed(status.message() == null ? MSG_PRICING_NO_RESPONSE : status.message());
            }
            return SabrePnrPricing.read(answer.document(), account, record, request, jsonMapper);
        } catch (SabreClient.SessionException e) {
            return new Pricing.Failed(e.getMessage());
        } catch (RuntimeException e) {
            log.error("[SabreImportPnrConnector][price] {} unreadable", record, e);
            return new Pricing.Failed(SabrePnrPricing.MSG_UNREADABLE);
        }
    }

    @Override
    public TicketOutcome issue(SupplierAccount account, TicketOrder order) {
        return ticketing.issue(account, jsonMapper.readValue(order.pnr().state(), SabrePnr.class),
                jsonMapper.readValue(order.pricingState(), SabreFare.class), order.remarks());
    }
}

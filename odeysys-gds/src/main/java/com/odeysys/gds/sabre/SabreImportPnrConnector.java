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
 * Import PNR of the supplier "Sabre": port of legacy {@code SabreConnector.getImportPNRRetrieveResult}. Off by default:
 * paying an imported PNR issues real tickets.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "odeysys.gds.import.enabled", havingValue = "true")
@RequiredArgsConstructor
public class SabreImportPnrConnector implements ImportPnrConnector {

    static final String MSG_NO_RESPONSE = "Sabre did not answer with this PNR, please try again.";
    static final String MSG_NOT_PRICED_YET = "Pricing an imported PNR is not available for Sabre yet.";

    private final SabreClient client;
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

    @Override
    public Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request) {
        return new Pricing.Failed(MSG_NOT_PRICED_YET);
    }

    @Override
    public TicketOutcome issue(SupplierAccount account, TicketOrder order) {
        return TicketOutcome.failed("ERR", MSG_NOT_PRICED_YET);
    }
}

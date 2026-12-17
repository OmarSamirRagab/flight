package com.odeysys.gds.amadeus;

import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.SoapReply;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static com.odeysys.gds.amadeus.AmadeusPnrReply.RETRIEVE;

/**
 * Import PNR of the supplier "Amadeus": port of legacy {@code AmadeusConnector.getImportPNRRetrieveResult}. Off by
 * default: paying an imported PNR issues real tickets.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "odeysys.gds.import.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AmadeusImportPnrConnector implements ImportPnrConnector {

    static final String MSG_NO_RESPONSE = "Amadeus did not answer with this PNR, please try again.";
    static final String MSG_NOT_PRICED_YET = "Pricing an imported PNR is not available for Amadeus yet.";

    private final AmadeusClient client;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(String supplierName) {
        return AmadeusClient.SUPPLIER.equalsIgnoreCase(supplierName);
    }

    /** Stateless, as legacy: nothing is changed and no session is left open. */
    @Override
    public Retrieval retrieve(SupplierAccount account, String pnr) {
        SoapReply reply;
        try {
            reply = client.stateless(account, RETRIEVE, AmadeusPnrReply.retrieve(pnr));
        } catch (AmadeusClient.SessionException e) {
            return new Retrieval.Failed(e.getMessage());
        }
        return switch (reply) {
            case SoapReply.Fault fault -> new Retrieval.Failed(fault.text());
            case SoapReply.NoAnswer none -> {
                log.warn("[AmadeusImportPnrConnector][retrieve] pnr={} not read: {}", pnr, none.reason());
                yield new Retrieval.Failed(MSG_NO_RESPONSE);
            }
            case SoapReply.Answer answer -> AmadeusPnrReply.reply(answer.document())
                    .map(record -> read(record, pnr)).orElse(new Retrieval.Failed(MSG_NO_RESPONSE));
        };
    }

    private Retrieval read(Element reply, String pnr) {
        try {
            Optional<String> error = AmadeusPnrReply.error(reply);
            if (AmadeusPnrReply.controlNumber(reply).isEmpty()) {
                return new Retrieval.Failed(error.orElse(MSG_NO_RESPONSE));
            }
            if (!AmadeusPnrReply.isPnr(reply, pnr)) {
                log.warn("[AmadeusImportPnrConnector][retrieve] pnr={} answered with another PNR", pnr);
                return new Retrieval.Failed(MSG_NO_RESPONSE);
            }
            return switch (AmadeusPnrReader.imported(reply, pnr, jsonMapper::writeValueAsString)) {
                case AmadeusPnrReader.Read.Pnr read -> new Retrieval.Found(read.imported());
                case AmadeusPnrReader.Read.Refused refused -> new Retrieval.Failed(
                        refused.message() == null ? MSG_NO_RESPONSE : refused.message());
            };
        } catch (RuntimeException e) {
            log.error("[AmadeusImportPnrConnector][read] pnr={} unreadable", pnr, e);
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

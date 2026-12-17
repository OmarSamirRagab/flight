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
 * Import PNR of the supplier "Amadeus": port of legacy {@code AmadeusConnector.getImportPNRRetrieveResult},
 * {@code getPricingOfSelectedSegmentAfterImportPNR} and {@code issueTicketForSelectedSegmentAfterImportPNR}. Off by
 * default: paying an imported PNR issues real tickets.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "odeysys.gds.import.enabled", havingValue = "true")
@RequiredArgsConstructor
public class AmadeusImportPnrConnector implements ImportPnrConnector {

    static final String MSG_NO_RESPONSE = "Amadeus did not answer with this PNR, please try again.";
    static final String MSG_PRICING_NO_RESPONSE = "The fare could not be checked with Amadeus, please try again.";
    static final String MSG_CHANGED = "The PNR was changed after it was read. Please import it again.";

    private final AmadeusClient client;
    private final AmadeusPnrTicketing ticketing;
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

    /**
     * Reads the PNR again and refuses it when its people or flights changed, then prices its flights stateless as
     * legacy: nothing is stored in the PNR.
     */
    @Override
    public Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request) {
        if (account.currency() == null) {
            log.error("[AmadeusImportPnrConnector][price] credential {} has no currency", account.credentialId());
            return new Pricing.Failed(MSG_PRICING_NO_RESPONSE);
        }
        AmadeusPnr record = jsonMapper.readValue(pnr.state(), AmadeusPnr.class);
        try {
            SoapReply read = client.stateless(account, RETRIEVE, AmadeusPnrReply.retrieve(record.locator()));
            if (!(read instanceof SoapReply.Answer answer)) {
                return new Pricing.Failed(read instanceof SoapReply.Fault fault ? fault.text()
                        : MSG_PRICING_NO_RESPONSE);
            }
            if (AmadeusPnrReply.reply(answer.document()).filter(r -> AmadeusPnrReply.isPnr(r, record.locator()))
                    .flatMap(AmadeusPnrReader::read).filter(now -> now.sameAs(record)).isEmpty()) {
                return new Pricing.Failed(MSG_CHANGED);
            }
            SoapReply reply = client.stateless(account, AmadeusPnrPricing.ACTION,
                    AmadeusPnrPricing.request(record, account.currency()));
            return switch (reply) {
                case SoapReply.Fault fault -> new Pricing.Failed(fault.text());
                case SoapReply.NoAnswer none -> {
                    log.warn("[AmadeusImportPnrConnector][price] {} not priced: {}", record, none.reason());
                    yield new Pricing.Failed(MSG_PRICING_NO_RESPONSE);
                }
                case SoapReply.Answer priced -> AmadeusPnrPricing.error(priced.document())
                        .<Pricing>map(Pricing.Failed::new)
                        .orElseGet(() -> AmadeusPnrPricing.read(priced.document(), account, record, request,
                                jsonMapper));
            };
        } catch (AmadeusClient.SessionException e) {
            return new Pricing.Failed(e.getMessage());
        } catch (RuntimeException e) {
            log.error("[AmadeusImportPnrConnector][price] {} unreadable", record, e);
            return new Pricing.Failed(AmadeusPnrPricing.MSG_UNREADABLE);
        }
    }

    @Override
    public TicketOutcome issue(SupplierAccount account, TicketOrder order) {
        if (account.currency() == null) {
            log.error("[AmadeusImportPnrConnector][issue] credential {} has no currency", account.credentialId());
            return TicketOutcome.failed("ERR", AmadeusPnrTicketing.MSG_NO_ANSWER);
        }
        return ticketing.issue(account, jsonMapper.readValue(order.pnr().state(), AmadeusPnr.class),
                jsonMapper.readValue(order.pricingState(), AmadeusFare.class), order.remarks());
    }
}

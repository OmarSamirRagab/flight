package com.odeysys.gds.galileo.importpnr;

import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.gds.galileo.GalileoSoap;
import com.odeysys.gds.galileo.importpnr.GalileoUapi.Reply;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

/**
 * Import PNR of the supplier "Galileo" over the Travelport Universal API: port of legacy
 * {@code GalileoConnector.getImportPNRRetrieveResult}, {@code getPricingOfSelectedSegmentAfterImportPNR} and
 * {@code issueTicketForSelectedSegmentAfterImportPNR}. The PNR is
 * priced and ticketed with the PCC it is read with.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.gds.import.enabled", havingValue = "true")
public class GalileoImportPnrConnector implements ImportPnrConnector {

    private static final String GALILEO = "Galileo";
    /** Legacy {@code WsErrorConstant.IMPORT_PNR_NO_RESPONSE}. */
    static final String MSG_NO_RESPONSE = "SECURED PNR - Please Queue The PNR And Try Again.!";
    static final String MSG_PRICING_NO_RESPONSE = "The fare could not be checked with Galileo, please try again.";

    private final GalileoUapi uapi;
    private final GalileoPnrTicketing ticketing;
    private final JsonMapper jsonMapper;

    @Override
    public boolean supports(String supplierName) {
        return GALILEO.equalsIgnoreCase(supplierName);
    }

    @Override
    public Retrieval retrieve(SupplierAccount account, String pnr) {
        if (!complete(account)) {
            return new Retrieval.Failed(MSG_NO_RESPONSE);
        }
        return switch (uapi.call(account, GalileoUapi.UNIVERSAL_RECORD, importRequest(account, pnr))) {
            case Reply.Fault fault -> new Retrieval.Failed(fault.text());
            case Reply.NoAnswer none -> {
                log.warn("[GalileoImportPnrConnector][retrieve] pnr={} not read: {}", pnr, none.reason());
                yield new Retrieval.Failed(MSG_NO_RESPONSE);
            }
            case Reply.Answer answer -> {
                try {
                    Optional<GalileoPnr> record = GalileoPnrReader.read(answer.document());
                    yield record.<Retrieval>map(r -> new Retrieval.Found(GalileoPnrReader.imported(answer.document(), r,
                            pnr, jsonMapper.writeValueAsString(r)))).orElseGet(() -> withoutFlights(answer, pnr));
                } catch (RuntimeException e) {
                    log.error("[GalileoImportPnrConnector][retrieve] pnr={} unreadable", pnr, e);
                    yield new Retrieval.Failed(null);
                }
            }
        };
    }

    /** A record without an air reservation is found, it just has nothing to import. */
    private static Retrieval withoutFlights(Reply.Answer answer, String pnr) {
        return GalileoSoap.first(answer.document(), "UniversalRecord").isEmpty() ? new Retrieval.Failed(MSG_NO_RESPONSE)
                : new Retrieval.Found(new ImportedPnr(pnr, null, null, null, null, false, List.of(), List.of(), null));
    }

    @Override
    public Pricing price(SupplierAccount account, ImportedPnr pnr, PriceRequest request) {
        if (!complete(account)) {
            return new Pricing.Failed(MSG_PRICING_NO_RESPONSE);
        }
        GalileoPnr record = jsonMapper.readValue(pnr.state(), GalileoPnr.class);
        return switch (uapi.call(account, GalileoUapi.AIR, GalileoPnrPricing.request(account, record))) {
            case Reply.Fault fault -> new Pricing.Failed(fault.text());
            case Reply.NoAnswer none -> {
                log.warn("[GalileoImportPnrConnector][price] {} not priced: {}", record, none.reason());
                yield new Pricing.Failed(MSG_PRICING_NO_RESPONSE);
            }
            case Reply.Answer answer -> {
                try {
                    yield GalileoPnrPricing.read(answer.document(), account, record, request, jsonMapper);
                } catch (RuntimeException e) {
                    log.error("[GalileoImportPnrConnector][price] {} unreadable", record, e);
                    yield new Pricing.Failed(GalileoPnrPricing.MSG_UNREADABLE);
                }
            }
        };
    }

    @Override
    public TicketOutcome issue(SupplierAccount account, TicketOrder order) {
        if (!complete(account)) {
            return TicketOutcome.failed("ERR", MSG_PRICING_NO_RESPONSE);
        }
        return ticketing.issue(account, jsonMapper.readValue(order.pnr().state(), GalileoPnr.class),
                jsonMapper.readValue(order.pricingState(), PricedFare.Solution.class), order.remarks());
    }

    static String importRequest(SupplierAccount account, String pnr) {
        return "<univ:UniversalRecordImportReq " + GalileoUapi.caller(account) + " ProviderCode=\"1G\" "
                + "ProviderLocatorCode=\"" + GalileoSoap.escape(pnr) + "\">"
                + "<com:BillingPointOfSaleInfo OriginApplication=\"uAPI\"/></univ:UniversalRecordImportReq>";
    }

    private static boolean complete(SupplierAccount account) {
        List<String> missing = GalileoUapi.missing(account);
        if (!missing.isEmpty() || account.currency() == null) {
            log.error("[GalileoImportPnrConnector][complete] credential {} has no {} currency={}",
                    account.credentialId(), missing, account.currency());
        }
        return missing.isEmpty() && account.currency() != null;
    }
}

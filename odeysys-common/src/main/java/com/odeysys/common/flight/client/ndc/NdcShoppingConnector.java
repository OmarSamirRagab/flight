package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.FareConfirmConnector;
import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.client.UpsellConnector;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ExchangeRateService;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Search through the internal NDC integration service for every supplier name in {@link NdcSupplierCatalog} (port
 * of legacy {@code NDCSearchOperation}). Supplier settings legacy hard-coded per supplier class and that matter for
 * search are the sets below.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NdcShoppingConnector implements ShoppingConnector, UpsellConnector, FareConfirmConnector {

    public static final String NAME = "ndc";
    private static final String SEARCH_PATH = "/api/FlightSearch/Search";
    private static final String UPSELL_PATH = "/api/FlightSearch/UpSelling";
    private static final String FARE_CONFIRM_PATH = "/api/FlightSearch/FareConfirm";
    private static final String FARE_CONFIRM_V2_PATH = "/api/V2/FlightSearch/FareConfirm";
    /**
     * Supplier names whose legacy class allowed upselling ({@code setUpSellingAllowed(true)}): AegeanUAE, the AJet,
     * SpiceJet, FlyDubai and Amadeus NDC families, NDCGal, NDCsbr, TravelportNdc.
     */
    private static final Set<String> UPSELL_SUPPLIERS = Set.of("AegeanUAE", "AJet", "AJetUSA", "AJetUAE", "AJetKSA",
            "AJetKWI", "NDCGal", "Spicejet", "SpiceJetKSA", "SpiceJetUAE", "SpiceJetUSA", "SpiceJetKWI", "FlyDubi",
            "FlyDubiUAE", "FlyDubaiKSA", "FlyDubaiUSA", "FlyDubaiKWI", "NDCsbr", "AmadeusNDC", "AmadeusUAENDC",
            "AmadeusKSANDC", "TravelportNdc");
    /**
     * Supplier names whose legacy class allowed the ancillary flow or the seat map ({@code isAncillaryFlowAllowed()} or
     * {@code isSeatMapAllowed()}), so {@code AbstractNDCIntegration.resolveVersion} sent them to the V2 operations: the
     * Aegean, AirCairo, AJet, Amadeus NDC (AmadeusXNDC), EgyptAir, Jazeera V4, Ethiopian, FlyAdeal, FlyDubai, FlyNas,
     * GulfAir, OmanAir, RiyadhAir, SpiceJet, Tarco and Turkish Airlines families and IndiaAirLine.
     */
    static final Set<String> V2_SUPPLIERS = Set.of(
            "AegeanNdc", "AegeanUAE", "AegeanKSA", "AegeanUSA", "AegeanKWI",
            "AirSMCairo", "AirSMCairoUSA", "AirSMCairoUAE", "AirSMCairoKSA", "AirCairoKWI",
            "AJet", "AJetUSA", "AJetUAE", "AJetKSA", "AJetKWI",
            "AmadeusNDC", "AmadeusUAENDC", "AmadeusKSANDC",
            "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI", "EgyptAirEgy",
            "ElJazeeraV4", "JazeeraV4EGY", "JazeeraV4KSA", "JazeeraV4UAE", "JazeeraV4KWI", "JazeeraV4USA",
            "EthiopianEGY", "EthiopianUAE", "EthiopianKSA", "EthiopianUSA",
            "FlyAdealNDC", "FlyAdealUSA", "FlyAdealUAE", "FlyAdealKSA", "FlyAdealKWI",
            "FlyDubi", "FlyDubiUAE", "FlyDubaiKSA", "FlyDubaiUSA", "FlyDubaiKWI",
            "FlyNasKSA", "FlyNas", "FlyNasUAE", "FlyNasUSA", "FlyNasKWI",
            "GulfAirEgy", "GulfAirUAE", "GulfAirKSA", "GulfAirUSA", "GulfAirKWI",
            "IndiaAirLine",
            "OmanAirNdc", "OmanAirKSA", "OmanAirUAE", "OmanAirUSA", "OmanAirKWI",
            "RiyadhAirEGY", "RiyadhAirKSA", "RiyadhAirUAE", "RiyadhAirUSA", "RiyadhAirKWI",
            "Spicejet", "SpiceJetKSA", "SpiceJetUAE", "SpiceJetUSA", "SpiceJetKWI",
            "Tarco", "TarcoUAE", "TarcoEGY", "TarcoKSA", "TarcoUSA", "TarcoKWI",
            "TurkishAirlines", "TurkishAirlinesUAE", "TurkishAirlinesKSA", "TurkishAirlinesUSA", "TurkishAirlinesKWI");
    /** Legacy {@code NDCGal}: the market comes from the credential's {@code PCC_NAME}. */
    private static final Set<String> GDS_SERVICES = Set.of("Galileo");
    /** Legacy {@code isSearchUpsellingAllowed}: AJet, FlyDubai and SpiceJet classes. */
    private static final Set<String> UPSELLING_SERVICES = Set.of("AJet", "FlyDubai", "SpiceJet");
    /** Legacy {@code ExchangeRateType.PER_CREDENTIAL}: FlyAdeal classes and FlyNasKSA. */
    private static final Set<String> PER_CREDENTIAL_RATE_SERVICES = Set.of("Flyadeal");
    private static final Set<String> PER_CREDENTIAL_RATE_SUPPLIERS = Set.of("FlyNasKSA");
    private static final Set<String> MARKETS = Set.of("EGY", "UAE", "KSA", "USA", "KWI");

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final ExchangeRateService exchangeRates;
    private final JsonMapper jsonMapper;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public boolean supports(SupplierAccount account) {
        return catalog.find(account.supplierName()).isPresent();
    }

    @Override
    public Result search(SupplierAccount account, FlightSearchQuery query, Context context) {
        NdcSupplierCatalog.NdcSupplier supplier = catalog.find(account.supplierName()).orElseThrow();
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return Result.failed("Credential " + account.credentialId() + " has no NDC_URL");
        }
        String market = market(supplier, account);
        NdcSearchApi.SearchRequest request = new NdcSearchApi.SearchRequest(
                supplier.serviceSupplier(), market, criteria(query), passengers(query), false, false,
                promoCodes(account, context), dealCodes(context),
                UPSELLING_SERVICES.contains(supplier.serviceSupplier()));
        NdcIntegrationClient.Endpoint endpoint = endpoint(url.get(), account);

        NdcSearchApi.SearchResponse response;
        try {
            response = client.post(endpoint, SEARCH_PATH, request, NdcSearchApi.SearchResponse.class,
                    context.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return Result.failed(describe(e));
        } catch (JacksonException e) {
            return Result.failed("Unreadable search answer: " + e.getOriginalMessage());
        }
        if (response.offers() == null || response.offers().isEmpty()) {
            return new Result(List.of(), null);
        }

        return new Result(limit(mapOffers(response, account, supplier, market, query, context), account.searchLimit()),
                null);
    }

    /**
     * Legacy {@code NDCSearchOperation}: the credential's {@code PROMO_CODE} first, then the admin promo codes of the
     * account, without duplicates; null (field omitted) when there is none.
     */
    static List<NdcSearchApi.Code> promoCodes(SupplierAccount account, Context context) {
        java.util.LinkedHashSet<String> codes = new java.util.LinkedHashSet<>();
        account.credential("PROMO_CODE").ifPresent(codes::add);
        codes.addAll(context.codes().promoCodes());
        return codes.isEmpty() ? null : codes.stream().map(NdcSearchApi.Code::new).toList();
    }

    /** Deal codes of the account (NDCGal and Ethiopian only, see {@code SearchCodesService}); null when none. */
    static List<NdcSearchApi.Code> dealCodes(Context context) {
        List<String> codes = context.codes().dealCodes();
        return codes.isEmpty() ? null : codes.stream().map(NdcSearchApi.Code::new).toList();
    }

    private static NdcIntegrationClient.Endpoint endpoint(String url, SupplierAccount account) {
        return new NdcIntegrationClient.Endpoint(url, account.credential("X_API_KEY").orElse(""),
                account.credential("CLIENT_ID").orElse(""), account.connectTimeoutMs(), account.readTimeoutMs());
    }

    /** Converts each priced offer to the agency currency; offers without an exchange rate are dropped. */
    private List<FlightOffer> mapOffers(NdcSearchApi.SearchResponse response, SupplierAccount account,
                                        NdcSupplierCatalog.NdcSupplier supplier, String market,
                                        FlightSearchQuery query, Context context) {
        boolean perCredentialRate = perCredentialRate(supplier.serviceSupplier(), account.supplierName());
        Map<String, Optional<BigDecimal>> rates = new HashMap<>();
        List<FlightOffer> offers = new ArrayList<>();
        for (NdcSearchApi.Offer offer : response.offers()) {
            if (offer.priceDetails() == null || offer.priceDetails().totalAmount() == null) {
                continue;
            }
            String supplierCurrency = offer.priceDetails().totalAmount().currency();
            Optional<BigDecimal> rate = rates.computeIfAbsent(String.valueOf(supplierCurrency),
                    c -> exchangeRates.rate(supplierCurrency, context.agencyCurrency(),
                            perCredentialRate ? account.credentialId() : null));
            if (rate.isEmpty()) {
                log.warn("[NdcShoppingConnector][search] no exchange rate {} -> {} for credential {}",
                        supplierCurrency, context.agencyCurrency(), account.credentialId());
                continue;
            }
            NdcOfferMapper.map(response, offer, new NdcOfferMapper.Context(account, supplier.serviceSupplier(),
                    market, query, context.agencyCurrency(), rate.get(), NAME,
                    !GDS_SERVICES.contains(supplier.serviceSupplier()))).ifPresent(offers::add);
        }
        return offers;
    }

    /** Not sold through a GDS (legacy {@code isLCCFlight}). */
    static boolean lcc(String serviceSupplier) {
        return !GDS_SERVICES.contains(serviceSupplier);
    }

    static boolean perCredentialRate(String serviceSupplier, String supplierName) {
        return PER_CREDENTIAL_RATE_SERVICES.contains(serviceSupplier)
                || PER_CREDENTIAL_RATE_SUPPLIERS.contains(supplierName);
    }

    @Override
    public boolean supportsUpsell(SupplierAccount account) {
        return supports(account) && UPSELL_SUPPLIERS.contains(account.supplierName());
    }

    /** Legacy {@code NDCUpSellingOperation}: other fare families of the offer, priced like search offers. */
    @Override
    public Result upsell(SupplierAccount account, FlightSearchQuery query, SupplierOfferState offer, Context context) {
        NdcSupplierCatalog.NdcSupplier supplier = catalog.find(account.supplierName()).orElseThrow();
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return Result.failed("Credential " + account.credentialId() + " has no NDC_URL");
        }
        String market = market(supplier, account);
        NdcSearchApi.UpsellRequest request = new NdcSearchApi.UpsellRequest(supplier.serviceSupplier(), market,
                offer.responseId(), offer.offerId());
        NdcSearchApi.UpsellResponse response;
        try {
            response = client.post(endpoint(url.get(), account), UPSELL_PATH, request,
                    NdcSearchApi.UpsellResponse.class, context.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return Result.failed(describe(e));
        } catch (JacksonException e) {
            return Result.failed("Unreadable upsell answer: " + e.getOriginalMessage());
        }
        if (response.upsellOffers() == null || response.upsellOffers().isEmpty()) {
            return new Result(List.of(), null);
        }
        return new Result(mapOffers(response.asSearchResponse(), account, supplier, market, query, context), null);
    }

    @Override
    public boolean supportsFareConfirm(SupplierAccount account) {
        return supports(account);
    }

    /**
     * Legacy {@code NDCFareConfirmOperation} (refactor = V1, v2 = V2): the supplier re-prices the searched offer. The
     * confirmed offer keeps the search response id in its state, with the confirmed offer id; it is converted to the
     * agency currency like a search offer.
     */
    @Override
    public FareConfirmConnector.Confirmation fareConfirm(SupplierAccount account, FlightSearchQuery query,
                                                   SupplierOfferState offer, Context context) {
        NdcSupplierCatalog.NdcSupplier supplier = catalog.find(account.supplierName()).orElseThrow();
        Optional<String> url = account.credential("NDC_URL");
        if (url.isEmpty()) {
            return FareConfirmConnector.Confirmation.failed("Credential " + account.credentialId() + " has no NDC_URL");
        }
        String market = market(supplier, account);
        boolean v2 = V2_SUPPLIERS.contains(account.supplierName());
        NdcSearchApi.FareConfirmResponse response;
        try {
            response = client.post(fareConfirmEndpoint(url.get(), account),
                    v2 ? FARE_CONFIRM_V2_PATH : FARE_CONFIRM_PATH,
                    fareConfirmRequest(v2, supplier.serviceSupplier(), market, offer),
                    NdcSearchApi.FareConfirmResponse.class, context.correlationId());
        } catch (NdcIntegrationClient.NdcCallException e) {
            return FareConfirmConnector.Confirmation.failed(describe(e));
        } catch (JacksonException e) {
            return FareConfirmConnector.Confirmation.failed("Unreadable fare-confirm answer: " + e.getOriginalMessage());
        }
        if (response.responseId() == null || response.selectedOffer() == null
                || response.selectedOffer().offerId() == null) {
            return FareConfirmConnector.Confirmation.failed("Fare-confirm answer without response id or selected offer");
        }
        List<FlightOffer> mapped = mapOffers(response.asSearchResponse(), account, supplier, market, query, context);
        if (mapped.isEmpty()) {
            return FareConfirmConnector.Confirmation.failed("Confirmed offer cannot be mapped or has no exchange rate");
        }
        FlightOffer confirmed = mapped.getFirst();
        String confirmedOfferId = response.selectedOffer().offerId();
        SupplierOfferState state = new SupplierOfferState(NAME, supplier.serviceSupplier(), market,
                offer.responseId(), confirmedOfferId, confirmed.state().journeyIds());
        confirmed = new FlightOffer(confirmed.supplierName(), confirmed.supplierType(), confirmed.credentialId(),
                confirmed.refundableInfo(), confirmed.journeys(), confirmed.paxFares(), confirmed.price(),
                confirmed.changeFee(), confirmed.cancelFee(), confirmed.multiCarrier(), confirmed.lcc(), state, null);
        return new FareConfirmConnector.Confirmation(confirmed, response.responseId(), confirmedOfferId,
                v2 ? response.selectedOffer().flags() : ConfirmedOfferFlags.NONE, null);
    }

    /** Legacy sent a null search response id when the offer had none (V2: also when it was empty). */
    static Object fareConfirmRequest(boolean v2, String serviceSupplier, String market, SupplierOfferState offer) {
        String searchResponseId = offer.responseId() == null || offer.responseId().isEmpty() ? null : offer.responseId();
        return v2
                ? new NdcSearchApi.FareConfirmV2Request(serviceSupplier, market, searchResponseId, searchResponseId,
                offer.offerId())
                : new NdcSearchApi.FareConfirmRequest(serviceSupplier, market, searchResponseId, offer.offerId());
    }

    /** {@code FARE_CONFIRM_AFTER_SEARCH_*} timeouts of the credential. */
    private static NdcIntegrationClient.Endpoint fareConfirmEndpoint(String url, SupplierAccount account) {
        return new NdcIntegrationClient.Endpoint(url, account.credential("X_API_KEY").orElse(""),
                account.credential("CLIENT_ID").orElse(""), account.fareConfirmConnectTimeoutMs(),
                account.fareConfirmReadTimeoutMs());
    }

    /** Legacy {@code SearchLimitUtil}: above the limit, the cheapest offers are kept. */
    static List<FlightOffer> limit(List<FlightOffer> offers, int searchLimit) {
        if (searchLimit <= 0 || offers.size() <= searchLimit) {
            return offers;
        }
        return offers.stream()
                .sorted(Comparator.comparing(offer -> offer.price().total()))
                .limit(searchLimit)
                .toList();
    }

    private static String market(NdcSupplierCatalog.NdcSupplier supplier, SupplierAccount account) {
        if (GDS_SERVICES.contains(supplier.serviceSupplier())) {
            Optional<String> pccName = account.credential("PCC_NAME");
            if (pccName.isPresent() && MARKETS.contains(pccName.get())) {
                return pccName.get();
            }
        }
        return supplier.market();
    }

    /** One way: the first leg only (legacy); round trip and multi-city: every leg. */
    private static List<NdcSearchApi.Criterion> criteria(FlightSearchQuery query) {
        List<FlightSearchQuery.Leg> legs = query.tripType() == TripType.ONE_WAY
                ? List.of(query.legs().getFirst()) : query.legs();
        return legs.stream()
                .map(leg -> new NdcSearchApi.Criterion(leg.origin(), leg.destination(), leg.date().toString()))
                .toList();
    }

    private static List<NdcSearchApi.Passenger> passengers(FlightSearchQuery query) {
        List<NdcSearchApi.Passenger> passengers = new ArrayList<>();
        for (PaxType type : PaxType.values()) {
            if (query.count(type) > 0) {
                passengers.add(new NdcSearchApi.Passenger(type.name(), query.count(type)));
            }
        }
        return passengers;
    }

    /** Short, loggable reason; error context values can echo supplier data, so only codes and messages are kept. */
    private String describe(NdcIntegrationClient.NdcCallException e) {
        if (e.status() == 0) {
            return e.getMessage();
        }
        try {
            NdcSearchApi.ErrorBody error = jsonMapper.readValue(e.body(), NdcSearchApi.ErrorBody.class);
            return "NDC " + e.status() + " " + error.errorCode() + ": " + error.errorMessage();
        } catch (RuntimeException parseError) {
            return "NDC " + e.status();
        }
    }
}

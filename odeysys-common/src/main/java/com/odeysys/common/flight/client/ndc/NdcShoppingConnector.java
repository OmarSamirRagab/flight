package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.client.UpsellConnector;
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
public class NdcShoppingConnector implements ShoppingConnector, UpsellConnector {

    public static final String NAME = "ndc";
    private static final String SEARCH_PATH = "/api/FlightSearch/Search";
    private static final String UPSELL_PATH = "/api/FlightSearch/UpSelling";
    /**
     * Supplier names whose legacy class allowed upselling ({@code setUpSellingAllowed(true)}): AegeanUAE, the AJet,
     * SpiceJet, FlyDubai and Amadeus NDC families, NDCGal, NDCsbr, TravelportNdc.
     */
    private static final Set<String> UPSELL_SUPPLIERS = Set.of("AegeanUAE", "AJet", "AJetUSA", "AJetUAE", "AJetKSA",
            "AJetKWI", "NDCGal", "Spicejet", "SpiceJetKSA", "SpiceJetUAE", "SpiceJetUSA", "SpiceJetKWI", "FlyDubi",
            "FlyDubiUAE", "FlyDubaiKSA", "FlyDubaiUSA", "FlyDubaiKWI", "NDCsbr", "AmadeusNDC", "AmadeusUAENDC",
            "AmadeusKSANDC", "TravelportNdc");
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
        boolean perCredentialRate = PER_CREDENTIAL_RATE_SERVICES.contains(supplier.serviceSupplier())
                || PER_CREDENTIAL_RATE_SUPPLIERS.contains(account.supplierName());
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

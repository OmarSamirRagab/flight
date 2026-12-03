package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.client.UpsellConnector;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Branded fares of a search offer (port of legacy {@code UpsellingService.getUpsellingResponse} and
 * {@code FlightWSService.getUpsellingFlights}). The offer is taken from {@link OfferStore}, not from the browser.
 * Upsell offers are priced like search offers, sorted by selling price minus discount (legacy
 * {@code FlightFareFilter}), filtered like search, and stored so they can be booked.
 */
@Slf4j
@Service
public class FlightUpsellService {

    private final SupplierAccountRepository accounts;
    private final List<UpsellConnector> connectors;
    private final OfferStore offerStore;
    private final OfferPricer pricer;
    private final FlightSearchService searchService;

    public FlightUpsellService(SupplierAccountRepository accounts, List<UpsellConnector> connectors,
                               OfferStore offerStore, OfferPricer pricer, FlightSearchService searchService) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.offerStore = offerStore;
        this.pricer = pricer;
        this.searchService = searchService;
    }

    /** @param supported false when the supplier offers no upselling (legacy {@code upsellingSupported:false}) */
    public record Outcome(boolean supported, Map<String, FlightOffer> offers,
                          com.odeysys.common.flight.model.TripType tripType) {
    }

    /** The offer expired, belongs to another agency, or the supplier could not answer. */
    public static class OfferNotAvailableException extends RuntimeException {
        public OfferNotAvailableException(String reason) {
            super(reason);
        }
    }

    public Outcome upsell(FlightSearchService.Searcher searcher, String offerId, boolean baggageFareOnly) {
        OfferStore.StoredOffer stored = offerStore.find(offerId, searcher.agencyCode())
                .orElseThrow(() -> new OfferNotAvailableException("offer " + offerId + " not found or expired"));
        FlightOffer selected = stored.offer();
        List<SupplierAccount> agencyAccounts = accounts.findSearchAccounts(searcher.agencyGroupId(),
                searcher.branchGroupId());
        Optional<SupplierAccount> account = agencyAccounts.stream()
                .filter(a -> a.credentialId() == selected.credentialId()).findFirst();
        if (account.isEmpty()) {
            throw new OfferNotAvailableException("credential " + selected.credentialId() + " no longer searchable");
        }
        Optional<UpsellConnector> connector = connectors.stream().filter(c -> c.supportsUpsell(account.get())).findFirst();
        if (connector.isEmpty() || selected.state() == null) {
            return new Outcome(false, Map.of(), null);
        }

        FlightSearchQuery original = stored.query();
        FlightSearchQuery query = new FlightSearchQuery(original.tripType(), original.legs(), original.adults(),
                original.children(), original.infants(), baggageFareOnly);
        ShoppingConnector.Result result = connector.get().upsell(account.get(), query, selected.state(),
                new ShoppingConnector.Context(searcher.agencyCurrency(), searcher.correlationId()));
        if (result.error() != null) {
            log.warn("[FlightUpsellService][upsell] {}: {}", selected.supplierName(), result.error());
            throw new OfferNotAvailableException(result.error());
        }

        Map<Integer, String> credentialNames = Map.of(account.get().credentialId(), account.get().credentialName());
        List<FlightOffer> priced = pricer.price(result.offers(), new OfferPricer.Context(searcher.countryId(),
                searcher.agencyGroupId(), String.valueOf(searcher.branchGroupId()), searcher.userId(),
                searcher.bookingFrom(), searcher.decimalCount(), searcher.agencyCurrency(), query, credentialNames,
                LocalDate.now()));
        List<FlightOffer> shown = priced.stream()
                .filter(offer -> offer.sellingTotal().signum() > 0 && SearchResultFilter.connectionsValid(offer))
                .sorted(Comparator.comparing(FlightUpsellService::priceBeforeAgencyMarkup))
                .toList();
        shown = searchService.applyResultFilters(shown, query);

        Map<String, FlightOffer> byId = new LinkedHashMap<>();
        Map<String, OfferStore.StoredOffer> toStore = new LinkedHashMap<>();
        for (FlightOffer offer : shown) {
            String id = UUID.randomUUID().toString();
            byId.put(id, offer);
            toStore.put(id, new OfferStore.StoredOffer(id, searcher.agencyCode(), searcher.userId(), query, offer,
                    true));
        }
        offerStore.saveAll(toStore);
        return new Outcome(true, byId, query.tripType());
    }

    /** Legacy {@code FlightFareFilter}: odeysysPrice - discount (agency markup not included). */
    private static java.math.BigDecimal priceBeforeAgencyMarkup(FlightOffer offer) {
        return offer.pricing() == null ? offer.price().total()
                : offer.pricing().sellingPrice().subtract(offer.pricing().discount());
    }
}

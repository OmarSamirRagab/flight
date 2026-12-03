package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.model.BlackoutRule;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SearchCodes;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.BlackoutFlightRepository;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs a flight search over every supplier account of the agency at once (one virtual thread per account) with
 * one overall deadline, and keeps the offers of the accounts that answered in time. Legacy created a thread pool per
 * search and waited for the slowest supplier without a deadline.
 */
@Slf4j
@Service
public class FlightSearchService {

    static final String FILTER_BY_CABIN_ALLOWED = "FILTER_BY_CABIN_ALLOWED";

    private final SupplierAccountRepository accounts;
    private final List<ShoppingConnector> connectors;
    private final OfferStore offerStore;
    private final OfferPricer pricer;
    private final SystemSettingService settings;
    private final BlackoutFlightRepository blackoutFlightRepository;
    private final PricingDataRepository referenceData;
    private final SupplierFiltrationService filtration;
    private final SearchCodesService searchCodes;
    private final SponsoredFlightService sponsoredFlights;
    private final Duration deadline;
    private final Semaphore permits;

    public FlightSearchService(SupplierAccountRepository accounts, List<ShoppingConnector> connectors,
                               OfferStore offerStore, OfferPricer pricer, SystemSettingService settings,
                               BlackoutFlightRepository blackoutFlightRepository, PricingDataRepository referenceData,
                               SupplierFiltrationService filtration, SearchCodesService searchCodes,
                               SponsoredFlightService sponsoredFlights,
                               @Value("${odeysys.flight.search.deadline:75s}") Duration deadline,
                               @Value("${odeysys.flight.search.max-concurrent:50}") int maxConcurrent) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.offerStore = offerStore;
        this.pricer = pricer;
        this.settings = settings;
        this.blackoutFlightRepository = blackoutFlightRepository;
        this.referenceData = referenceData;
        this.filtration = filtration;
        this.searchCodes = searchCodes;
        this.sponsoredFlights = sponsoredFlights;
        this.deadline = deadline;
        this.permits = new Semaphore(maxConcurrent);
    }

    /** Who searches; offers are stored for this agency and user. */
    /**
     * @param countryId    session country (pricing rules); @param bookingFrom session bookingFrom;
     * @param decimalCount session currency decimal count (pricing rounding)
     */
    public record Searcher(int agencyGroupId, int branchGroupId, String agencyCode, int userId,
                           String agencyCurrency, String correlationId, String countryId, Integer bookingFrom,
                           int decimalCount) {
    }

    /**
     * @param offers by offer id, in supplier then supplier order; @param errors one line per failed account;
     * @param sponsoredOfferId the offer shown as sponsored, or null
     */
    public record Outcome(boolean hasAccounts, Map<String, FlightOffer> offers, List<String> errors,
                          String sponsoredOfferId) {
        public Outcome(boolean hasAccounts, Map<String, FlightOffer> offers, List<String> errors) {
            this(hasAccounts, offers, errors, null);
        }
    }

    /** Thrown when the server already runs its maximum of searches (legacy token bucket). */
    public static class TooManySearchesException extends RuntimeException {
        public TooManySearchesException() {
            super("Too many concurrent flight searches");
        }
    }

    public Outcome search(Searcher searcher, FlightSearchQuery query) {
        if (!permits.tryAcquire()) {
            throw new TooManySearchesException();
        }
        try {
            return run(searcher, query);
        } finally {
            permits.release();
        }
    }

    private record Task(SupplierAccount account, Future<ShoppingConnector.Result> future) {
    }

    private Outcome run(Searcher searcher, FlightSearchQuery query) {
        List<SupplierAccount> searchAccounts = filtration.filter(accounts.findSearchAccounts(searcher.agencyGroupId(),
                searcher.branchGroupId()), query, searcher.agencyCurrency());
        Map<Integer, SearchCodes> codes = searchCodes.codes(searchAccounts, query);
        List<String> errors = new ArrayList<>();
        ShoppingConnector.Context context = new ShoppingConnector.Context(searcher.agencyCurrency(),
                searcher.correlationId());

        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        List<Task> tasks = new ArrayList<>();
        try {
            for (SupplierAccount account : searchAccounts) {
                Optional<ShoppingConnector> connector = connectors.stream().filter(c -> c.supports(account)).findFirst();
                if (connector.isEmpty()) {
                    // Not rewritten yet (GDS / LCC direct connectors): skipped, not an error for the agent.
                    log.info("[FlightSearchService][run] no connector for supplier {}", account.supplierName());
                    continue;
                }
                tasks.add(new Task(account, executor.submit(() -> connector.get().search(account, query,
                        context.withCodes(codes.getOrDefault(account.credentialId(), SearchCodes.NONE))))));
            }
            if (tasks.isEmpty()) {
                return new Outcome(false, Map.of(), List.of());
            }

            long end = System.nanoTime() + deadline.toNanos();
            List<FlightOffer> offers = new ArrayList<>();
            for (Task task : tasks) {
                String label = task.account().supplierName() + "/" + task.account().credentialId();
                try {
                    ShoppingConnector.Result result = task.future().get(Math.max(0, end - System.nanoTime()),
                            TimeUnit.NANOSECONDS);
                    offers.addAll(result.offers());
                    if (result.error() != null) {
                        errors.add(label + ": " + result.error());
                    }
                } catch (TimeoutException e) {
                    task.future().cancel(true);
                    errors.add(label + ": no answer within " + deadline.toSeconds() + "s");
                } catch (ExecutionException e) {
                    log.error("[FlightSearchService][run] {} failed", label, e.getCause());
                    errors.add(label + ": " + e.getCause().getClass().getSimpleName());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    errors.add(label + ": interrupted");
                    break;
                }
            }
            errors.forEach(error -> log.warn("[FlightSearchService][run] {}", error));
            Map<Integer, String> credentialNames = new java.util.HashMap<>();
            searchAccounts.forEach(a -> credentialNames.put(a.credentialId(), a.credentialName()));
            List<FlightOffer> priced = pricer.price(offers, new OfferPricer.Context(searcher.countryId(),
                    searcher.agencyGroupId(), String.valueOf(searcher.branchGroupId()), searcher.userId(),
                    searcher.bookingFrom(), searcher.decimalCount(), searcher.agencyCurrency(), query,
                    credentialNames, java.time.LocalDate.now()));
            priced = removeBlacklisted(priced, query);
            priced = applyResultFilters(priced, query);
            Map<String, FlightOffer> result = store(searcher, query, SearchResultFilter.apply(priced, query.tripType()));
            return new Outcome(true, result, List.copyOf(errors),
                    sponsoredFlights.sponsoredOfferId(searcher.countryId(), query.tripType(), result));
        } finally {
            // Not close(): it would wait for suppliers still reading past the deadline.
            executor.shutdownNow();
        }
    }

    /** Legacy blacklist ({@code TT_TS_BLACKLIST_FLIGHTS}), search only: legacy upselling did not apply it. */
    private List<FlightOffer> removeBlacklisted(List<FlightOffer> offers, FlightSearchQuery query) {
        List<BlackoutRule> rules = blackoutFlightRepository.activeRules();
        if (rules.isEmpty() || offers.isEmpty()) {
            return offers;
        }
        java.util.Set<String> codes = new java.util.HashSet<>();
        offers.forEach(o -> o.journeys().forEach(j -> j.segments().forEach(s -> {
            codes.add(s.origin());
            codes.add(s.destination());
        })));
        Map<String, String> countries = new java.util.HashMap<>();
        referenceData.airports(codes).forEach((code, airport) -> {
            if (airport.countryId() != null) {
                countries.put(code, String.valueOf(airport.countryId()));
            }
        });
        return BlackoutFlightFilter.filter(offers, query, rules, countries);
    }

    /** Legacy order after pricing: baggage-only, then the cabin filter when the setting is on. */
    List<FlightOffer> applyResultFilters(List<FlightOffer> offers, FlightSearchQuery query) {
        List<FlightOffer> result = query.baggageFareOnly() ? ResultFilters.baggageOnly(offers, query.tripType()) : offers;
        return settings.isActionEnabled(FILTER_BY_CABIN_ALLOWED) ? ResultFilters.cabin(result, query) : result;
    }

    private Map<String, FlightOffer> store(Searcher searcher, FlightSearchQuery query, List<FlightOffer> offers) {
        Map<String, FlightOffer> byId = new LinkedHashMap<>();
        Map<String, OfferStore.StoredOffer> stored = new LinkedHashMap<>();
        for (FlightOffer offer : offers) {
            String offerId = UUID.randomUUID().toString();
            byId.put(offerId, offer);
            stored.put(offerId, new OfferStore.StoredOffer(offerId, searcher.agencyCode(), searcher.userId(), query,
                    offer));
        }
        offerStore.saveAll(stored);
        return byId;
    }
}

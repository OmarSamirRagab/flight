package com.odeysys.common.flight.search;

import com.odeysys.common.flight.connector.ShoppingConnector;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.supplier.SupplierAccount;
import com.odeysys.common.flight.supplier.SupplierAccountRepository;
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

    private final SupplierAccountRepository accounts;
    private final List<ShoppingConnector> connectors;
    private final OfferStore offerStore;
    private final Duration deadline;
    private final Semaphore permits;

    public FlightSearchService(SupplierAccountRepository accounts, List<ShoppingConnector> connectors,
                               OfferStore offerStore,
                               @Value("${odeysys.flight.search.deadline:75s}") Duration deadline,
                               @Value("${odeysys.flight.search.max-concurrent:50}") int maxConcurrent) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.offerStore = offerStore;
        this.deadline = deadline;
        this.permits = new Semaphore(maxConcurrent);
    }

    /** Who searches; offers are stored for this agency and user. */
    public record Searcher(int agencyGroupId, int branchGroupId, String agencyCode, int userId,
                           String agencyCurrency, String correlationId) {
    }

    /** @param offers by offer id, in supplier then supplier order; @param errors one line per failed account */
    public record Outcome(boolean hasAccounts, Map<String, FlightOffer> offers, List<String> errors) {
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
        List<SupplierAccount> searchAccounts = accounts.findSearchAccounts(searcher.agencyGroupId(),
                searcher.branchGroupId());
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
                tasks.add(new Task(account, executor.submit(() -> connector.get().search(account, query, context))));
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
            return new Outcome(true, store(searcher, query, SearchResultFilter.apply(offers, query.tripType())),
                    List.copyOf(errors));
        } finally {
            // Not close(): it would wait for suppliers still reading past the deadline.
            executor.shutdownNow();
        }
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

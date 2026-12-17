package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.FareConfirmConnector;
import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Fare confirmation of a stored search or branded-fare offer (port of legacy {@code FareConfirmAppPortalServiceImpl}
 * and the NDC fare-confirm operations). The supplier re-prices the offer, the confirmed offer goes through the same
 * pricing as search, and it is kept on the server under a new flight token until booking.
 * <ul>
 *   <li>Branded-fare offers are not sent to the supplier again (legacy {@code RefactoredNDCConnector} returned the
 *       option as it was): the stored offer is the confirmed one.</li>
 *   <li>The discount offer shown on the result is the stored one: legacy carried the old offer fields over
 *       ({@code setFareRulesData}) instead of looking it up again.</li>
 *   <li>Legacy wrote supplier-action and failed-rule audit rows through stored procedures here; not ported (no
 *       database writes).</li>
 * </ul>
 */
@Slf4j
@Service
public class FareConfirmationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final OfferStore offerStore;
    private final SupplierAccountRepository accounts;
    private final List<FareConfirmConnector> connectors;
    private final OfferPricer pricer;
    private final FlightTokenStore tokenStore;
    private final Clock clock;

    @Autowired
    public FareConfirmationService(OfferStore offerStore, SupplierAccountRepository accounts,
                                   List<FareConfirmConnector> connectors, OfferPricer pricer,
                                   FlightTokenStore tokenStore) {
        this(offerStore, accounts, connectors, pricer, tokenStore, Clock.systemDefaultZone());
    }

    FareConfirmationService(OfferStore offerStore, SupplierAccountRepository accounts,
                            List<FareConfirmConnector> connectors, OfferPricer pricer, FlightTokenStore tokenStore,
                            Clock clock) {
        this.offerStore = offerStore;
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.pricer = pricer;
        this.tokenStore = tokenStore;
        this.clock = clock;
    }

    /**
     * @param token       the new flight token
     * @param flight      what is stored under it
     * @param storedOffer the offer as the search (or branded fares) showed it
     */
    public record Outcome(String token, ConfirmedFlight flight, FlightOffer storedOffer) {
    }

    /** The offer expired, belongs to another agency, or the supplier cannot confirm it. */
    public static class OfferNotAvailableException extends RuntimeException {
        public OfferNotAvailableException(String reason) {
            super(reason);
        }
    }

    /**
     * @param offerId     id of a stored search or branded-fare offer
     * @param agentMarkup the agent's on-the-fly markup; null and negative amounts count as 0
     */
    public Outcome confirm(FlightSearchService.Searcher searcher, String offerId, BigDecimal agentMarkup) {
        OfferStore.StoredOffer stored = offerStore.find(offerId, searcher.agencyCode())
                .orElseThrow(() -> new OfferNotAvailableException("offer " + offerId + " not found or expired"));
        FlightOffer selected = stored.offer();
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == selected.credentialId()).findFirst()
                .orElseThrow(() -> new OfferNotAvailableException(
                        "credential " + selected.credentialId() + " no longer searchable"));
        if (selected.state() == null) {
            throw new OfferNotAvailableException("offer " + offerId + " has no supplier state");
        }
        BigDecimal markup = agentMarkup == null || agentMarkup.signum() < 0 ? BigDecimal.ZERO : agentMarkup;

        ConfirmedFlight flight = stored.upsell()
                ? confirmedFlight(searcher, stored, markup, selected, false, selected.state().responseId(),
                selected.state().offerId(), ConfirmedOfferFlags.NONE)
                : confirmWithSupplier(searcher, stored, account, markup);
        String token = newToken();
        tokenStore.save(token, flight);
        log.info("[FareConfirmationService][confirm] agency={} supplier={} upsell={} fareMismatch={}",
                searcher.agencyCode(), selected.supplierName(), stored.upsell(), flight.fareMismatch());
        return new Outcome(token, flight, selected);
    }

    /** Deletes the flight of the token when it belongs to the agent (legacy {@code removeTokenFromCache}). */
    public void release(String token, String agencyCode, int userId) {
        tokenStore.delete(token, agencyCode, userId);
    }

    private ConfirmedFlight confirmWithSupplier(FlightSearchService.Searcher searcher, OfferStore.StoredOffer stored,
                                                SupplierAccount account, BigDecimal markup) {
        FlightOffer selected = stored.offer();
        Optional<FareConfirmConnector> connector = connectors.stream()
                .filter(c -> c.supportsFareConfirm(account)).findFirst();
        if (connector.isEmpty()) {
            throw new OfferNotAvailableException("no fare-confirm connector for " + account.supplierName());
        }
        FareConfirmConnector.Confirmation result = connector.get().fareConfirm(account, stored.query(),
                selected.state(), new ShoppingConnector.Context(searcher.agencyCurrency(), searcher.correlationId()));
        if (result.error() != null || result.offer() == null) {
            log.warn("[FareConfirmationService][confirmWithSupplier] {}/{}: {}", account.supplierName(),
                    account.credentialId(), result.error());
            throw new OfferNotAvailableException(String.valueOf(result.error()));
        }

        List<FlightOffer> priced = pricer.price(List.of(result.offer()),
                pricingContext(searcher, stored.query(), account, LocalDate.now(clock)));
        if (priced.isEmpty()) {
            throw new OfferNotAvailableException("confirmed offer of " + account.supplierName() + " dropped by pricing");
        }
        FlightOffer confirmed = keepDiscountOffer(priced.getFirst(), selected);
        // Legacy compared the supplier totals (agency currency) of the searched and the confirmed option.
        boolean fareMismatch = selected.price().total().compareTo(confirmed.price().total()) != 0;
        return confirmedFlight(searcher, stored, markup, confirmed, fareMismatch, result.fareConfirmResponseId(),
                result.confirmedOfferId(), result.flags());
    }

    /** The pricing context of the agent for one supplier account (also used by the fare recheck). */
    public static OfferPricer.Context pricingContext(FlightSearchService.Searcher searcher, FlightSearchQuery query,
                                              SupplierAccount account, LocalDate today) {
        return new OfferPricer.Context(searcher.countryId(), searcher.agencyGroupId(),
                String.valueOf(searcher.branchGroupId()), searcher.userId(), searcher.bookingFrom(),
                searcher.decimalCount(), searcher.agencyCurrency(), query,
                Map.of(account.credentialId(), account.credentialName()), today);
    }

    /** The confirmed prices with the discount offer of the stored offer. */
    static FlightOffer keepDiscountOffer(FlightOffer confirmed, FlightOffer stored) {
        FlightOffer.Pricing pricing = confirmed.pricing();
        if (pricing == null) {
            return confirmed;
        }
        FlightOffer.DiscountOffer storedOffer = stored.pricing() == null ? null : stored.pricing().offer();
        return confirmed.withPricing(new FlightOffer.Pricing(pricing.perPax(), pricing.markup(), pricing.discount(),
                pricing.serviceCharge(), pricing.sellingPrice(), pricing.agencyMarkup(), storedOffer));
    }

    private ConfirmedFlight confirmedFlight(FlightSearchService.Searcher searcher, OfferStore.StoredOffer stored,
                                            BigDecimal markup, FlightOffer confirmed, boolean fareMismatch,
                                            String fareConfirmResponseId, String confirmedOfferId,
                                            ConfirmedOfferFlags flags) {
        String searchResponseId = stored.offer().state().responseId();
        String bookingCycleId = searchResponseId == null || searchResponseId.isBlank()
                ? UUID.randomUUID().toString() : searchResponseId;
        return new ConfirmedFlight(searcher.userId(), searcher.agencyCode(), stored.query().tripType(), fareMismatch,
                bookingCycleId, markup, stored.query(), confirmed, fareConfirmResponseId, confirmedOfferId, flags,
                stored.upsell(), clock.instant());
    }

    /** 256 random bits, Base64url without padding (43 characters). */
    public static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}

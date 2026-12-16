package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SegmentFareRules;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.ChargeRuleRepository;
import com.odeysys.common.flight.repository.ChargeRuleRepository.ChargeRule;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fare rules of a search result before it is confirmed (port of legacy {@code FareRuleServiceImpl.searchFareRuleCheck}
 * and {@code getLCCFareRuleV2}). The offer comes from the server store, not from the browser's copy as in legacy.
 */
@Service
@RequiredArgsConstructor
public class OfferFareRuleService {

    private final OfferStore offerStore;
    private final PaxFareRuleService fareRules;
    private final SupplierAccountRepository accounts;
    private final PassengerStepRepository airports;
    private final ChargeRuleRepository chargeRules;

    /** The offer expired or belongs to another agency. */
    public static class OfferNotFoundException extends RuntimeException {
        public OfferNotFoundException(String offerId) {
            super("offer " + offerId + " not found or expired");
        }
    }

    /** The supplier's full rules text; empty when there is none or the supplier does not allow it. */
    public Optional<List<SegmentFareRules>> fullRules(String agencyCode, String offerId) {
        OfferStore.StoredOffer stored = offer(agencyCode, offerId);
        return fareRules.fareRules(stored.offer(), stored.query());
    }

    /**
     * The back office's charge rules of the offer's supplier, its first marketing airline and the countries of its
     * first journey, valid from the first departure to the last arrival of that journey (legacy
     * {@code prepareFareRuleModal}). An airport without a country gives none (legacy failed).
     */
    public List<ChargeRule> chargeRules(FlightSearchService.Searcher searcher, String offerId) {
        FlightOffer offer = offer(searcher.agencyCode(), offerId).offer();
        Optional<SupplierAccount> account = accounts
                .findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId()).stream()
                .filter(a -> a.credentialId() == offer.credentialId()).findFirst();
        if (account.isEmpty() || offer.journeys().isEmpty()) {
            return List.of();
        }
        List<FlightOffer.Segment> segments = offer.journeys().getFirst().segments();
        FlightOffer.Segment first = segments.getFirst();
        FlightOffer.Segment last = segments.getLast();
        Map<String, AirportCountry> countries = airports.airportCountries(
                new HashSet<>(List.of(first.origin(), last.destination())));
        AirportCountry origin = countries.get(first.origin());
        AirportCountry destination = countries.get(last.destination());
        if (origin == null || origin.countryId() == null || destination == null || destination.countryId() == null) {
            return List.of();
        }
        return chargeRules.find(account.get().supplierId(), first.marketingCarrier(), origin.countryId(),
                destination.countryId(), first.departure().toLocalDate(), last.arrival().toLocalDate());
    }

    private OfferStore.StoredOffer offer(String agencyCode, String offerId) {
        return offerStore.find(offerId, agencyCode).orElseThrow(() -> new OfferNotFoundException(offerId));
    }
}

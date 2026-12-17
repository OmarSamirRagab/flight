package com.odeysys.common.reissue.service;

import com.odeysys.common.error.api.ErrorDetail;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.GoneException;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.error.exception.ServiceUnavailableException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.reissue.ReissueErrorCode;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.client.CoreServiceReissueClient.Answer;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.dto.ReissueFareResponse;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Journey;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.Pricing;
import com.odeysys.common.reissue.dto.ReissueGraph.SegmentDetails;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * {@code POST cache-offer} and {@code GET fare-confirmation}: legacy {@code ReissueAppServiceImpl.fareConfirmation}
 * and {@code fareRecheck}. Selecting an offer takes the booking's reissue lock and holds the offer until book; an offer
 * the supplier prices only on request is repriced first. Nothing here moves money or changes the booking.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueHoldService {

    private final ReissueGuards guards;
    private final ReissueSession session;
    private final ReissueHoldStore store;
    private final ReissueLockStore locks;
    private final CoreServiceReissueClient client;
    private final ReissueOfferMapper mapper;
    private final ReissuePricer pricer;
    private final ReissueSearchService search;

    /** Selects one offer of the search: checks it, locks the booking, reprices when the supplier wants it, holds it. */
    public ReissueFareResponse.Hold cacheOffer(String bookingRef, Graph request, ReissueActor actor) {
        log.info("[ReissueHoldService][cacheOffer] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        if (request == null || request.offers() == null || request.offers().size() != 1) {
            BadRequestException cardinality = new BadRequestException(ReissueErrorCode.REISSUE_CACHE_OFFER_CARDINALITY,
                    ReissueMessages.CACHE_OFFER_CARDINALITY);
            cardinality.addDetails(List.of(ErrorDetail.of("offers", null, ReissueMessages.CACHE_OFFER_CARDINALITY)));
            throw cardinality;
        }
        String offerId = request.offers().keySet().iterator().next();
        Metadata state = verifiedState(bookingRef, offerId, request.offers().get(offerId));
        Graph selected = searchedOffer(bookingRef, actor.userId(), offerId, state);
        Offer offer = selected.offers().get(offerId);
        if (!state.fareConfirmRequired()) {
            Money total = offer.reissuePricing() == null ? null : offer.reissuePricing().totalPayable();
            if (total == null || total.amount() == null) {
                throw new ConflictException(ReissueMessages.OFFER_INCOMPLETE);
            }
            if (total.amount().signum() <= 0) {
                throw new ConflictException(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
            }
        }
        ReissueBooking booking = context.booking();
        selected = selected.withTripType(ReissueOfferMapper.tripType(booking, selected));
        ReissueLockStore.Owner owner = ReissueLockStore.Owner.fresh(actor.userId());
        if (!locks.acquire(bookingRef, owner)) {
            throw new ConflictException(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);
        }
        try {
            HeldOffer held = new HeldOffer(bookingRef, actor.userId(), owner.holdId(), selected, state.responseId(),
                    state.offerId(), state.repriceRequired(), state.expiresAt());
            Money oldPrice;
            Money currentPrice;
            int fareStatus;
            if (state.fareConfirmRequired()) {
                Graph repriced = repriced(context, held, actor);
                currentPrice = checkedTotal(booking, repriced);
                if (currentPrice.amount().signum() <= 0) {
                    throw new ConflictException(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
                }
                rejectIfSessionExpired(null, held);
                held = held.withSelectedOffer(repriced);
                Money searchPrice = offer.reissuePricing() == null ? null : offer.reissuePricing().totalPayable();
                oldPrice = searchPrice != null && searchPrice.amount() != null ? searchPrice : null;
                fareStatus = oldPrice == null ? ReissueFareResponse.UP : ReissueFareResponse.compare(oldPrice,
                        currentPrice);
            } else {
                // The last point the price can be refused: nothing checks it again without a reprice.
                checkedTotal(booking, selected);
                oldPrice = offer.reissuePricing().totalPayable();
                currentPrice = oldPrice;
                fareStatus = ReissueFareResponse.EQUAL;
            }
            if (!ReissueSearchService.matchesBookedItinerary(held.selectedOffer(), single(held.selectedOffer()),
                    booking)) {
                throw new ConflictException(ReissueMessages.OFFER_INCOMPLETE);
            }
            String token = store.hold(held);
            log.info("[ReissueHoldService][cacheOffer] booking={} outcome=OFFER_CACHED", bookingRef);
            return new ReissueFareResponse.Hold(oldPrice, currentPrice, fareStatus,
                    fareStatus == ReissueFareResponse.EQUAL ? null : ReissuePricer.foldIntoBase(held.selectedOffer()),
                    token);
        } catch (RuntimeException e) {
            // Never leave a lock behind for a selection that did not end in a held offer.
            locks.release(bookingRef, owner);
            log.info("[ReissueHoldService][cacheOffer] booking={} outcome=REJECTED:{}", bookingRef,
                    e.getClass().getSimpleName());
            throw e;
        }
    }

    /** Re-checks the held price when the supplier has a reprice step; a new price replaces the held offer. */
    public ReissueFareResponse.Check fareConfirmation(String bookingRef, String token, ReissueActor actor) {
        log.info("[ReissueHoldService][fareConfirmation] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        HeldOffer held = ownedHeldOffer(bookingRef, token, actor.userId());
        Money oldPrice = heldTotal(held);
        Graph rechecked = held.selectedOffer();
        Money currentPrice = oldPrice;
        if (held.repriceRequired()) {
            rechecked = repriced(context, held, actor);
            currentPrice = checkedTotal(context.booking(), rechecked);
            rejectIfSessionExpired(token, held);
            if (!store.update(token, held.withSelectedOffer(rechecked))) {
                throw new GoneException(ReissueMessages.HELD_OFFER_EXPIRED);
            }
        }
        int fareStatus = ReissueFareResponse.compare(oldPrice, currentPrice);
        log.info("[ReissueHoldService][fareConfirmation] booking={} outcome=FARE_CONFIRMED:{}", bookingRef, fareStatus);
        return new ReissueFareResponse.Check(oldPrice, currentPrice, fareStatus,
                fareStatus == ReissueFareResponse.EQUAL ? null : ReissuePricer.foldIntoBase(rechecked));
    }

    // ---------------------------------------------------------------- the held offer

    /** Legacy {@code ownedHeldOffer}: the caller's current hold of this booking, within its session. */
    public HeldOffer ownedHeldOffer(String bookingRef, String token, String userId) {
        HeldOffer held = store.read(token).orElseThrow(() -> new GoneException(ReissueMessages.HELD_OFFER_EXPIRED));
        if (!Objects.equals(bookingRef, held.bookingRef()) || !Objects.equals(userId, held.userId())) {
            throw new ConflictException(ReissueMessages.HELD_OFFER_INVALID);
        }
        // The lock expired, was released, or holds a newer selection of the same user.
        if (!new ReissueLockStore.Owner(held.userId(), held.holdId(), false).sameHold(locks.current(bookingRef))) {
            throw new GoneException(ReissueMessages.HELD_OFFER_EXPIRED);
        }
        rejectIfSessionExpired(token, held);
        return held;
    }

    /**
     * A held offer whose search session ended is refused and freed, so the booking is not blocked until the lock's
     * TTL. While a book runs nothing is freed: its outcome is not known yet.
     */
    void rejectIfSessionExpired(String token, HeldOffer held) {
        if (!ReissueSession.isPast(held.expiresAt())) {
            return;
        }
        ReissueLockStore.Owner current = locks.current(held.bookingRef());
        if (current != null && current.committing()) {
            throw new ConflictException(ReissueMessages.REISSUE_IN_PROGRESS);
        }
        locks.release(held.bookingRef(), new ReissueLockStore.Owner(held.userId(), held.holdId(), false));
        if (token != null) {
            store.delete(token);
        }
        throw new GoneException(ReissueMessages.SEARCH_RESULTS_EXPIRED);
    }

    /** The hold must carry a price; cache-offer guarantees it. */
    static Money heldTotal(HeldOffer held) {
        Pricing pricing = pricingOf(held.selectedOffer());
        Money total = pricing == null ? null : pricing.totalPayable();
        if (total == null || total.amount() == null) {
            throw new ConflictException(ReissueMessages.HELD_OFFER_EXPIRED);
        }
        return total;
    }

    // ---------------------------------------------------------------- selection checks

    /**
     * The selected offer's signed state: 400 when missing, foreign or sent under another offer's key, 410 when its
     * session ended.
     */
    private Metadata verifiedState(String bookingRef, String offerId, Offer offer) {
        Metadata metadata = offer == null ? null : offer.metadata();
        if (metadata == null || !Metadata.TYPE.equals(metadata.metadataType())) {
            throw new BadRequestException(ReissueMessages.INVALID_SEARCH_METADATA);
        }
        if (metadata.signature() == null || metadata.signature().isBlank()) {
            throw new GoneException(ReissueMessages.SEARCH_RESULTS_EXPIRED);
        }
        if (!session.valid(metadata, bookingRef)) {
            if (ReissueSession.isPast(metadata.expiresAt())) {
                throw new GoneException(ReissueMessages.SEARCH_RESULTS_EXPIRED);
            }
            throw new BadRequestException(ReissueMessages.INVALID_SEARCH_METADATA);
        }
        if (!Objects.equals(metadata.offerId(), offerId)) {
            throw new BadRequestException(ReissueMessages.INVALID_SEARCH_METADATA);
        }
        return metadata;
    }

    /**
     * The offer as the server priced it in this user's latest search, with the dictionaries it uses. Legacy held the
     * browser's copy, whose prices it did not sign.
     */
    private Graph searchedOffer(String bookingRef, String userId, String offerId, Metadata state) {
        Graph results = store.search(bookingRef, userId).orElseThrow(() ->
                new GoneException(ReissueMessages.SEARCH_RESULTS_EXPIRED));
        Offer offer = results.offers() == null ? null : results.offers().get(offerId);
        if (offer == null || offer.metadata() == null || !state.signature().equals(offer.metadata().signature())) {
            throw new GoneException(ReissueMessages.SEARCH_RESULTS_EXPIRED);
        }
        return onlyOffer(results, offerId, offer);
    }

    /** One offer and the journeys, segments, price classes and baggage it refers to. */
    static Graph onlyOffer(Graph graph, String offerId, Offer offer) {
        Map<String, Journey> journeys = new LinkedHashMap<>();
        Set<String> segmentIds = new LinkedHashSet<>();
        Set<String> classIds = new LinkedHashSet<>();
        Set<String> baggageIds = new LinkedHashSet<>();
        offer.journeyReferenceIds().forEach(id -> {
            Journey journey = graph.journeys() == null ? null : graph.journeys().get(id);
            if (journey != null) {
                journeys.put(id, journey);
                segmentIds.addAll(journey.segmentReferenceIds());
            }
        });
        if (offer.passengerFareBreakdowns() != null) {
            offer.passengerFareBreakdowns().stream().filter(Objects::nonNull)
                    .filter(f -> f.segmentDetails() != null).flatMap(f -> f.segmentDetails().stream())
                    .filter(Objects::nonNull).forEach((SegmentDetails d) -> {
                        if (d.priceClassReferenceId() != null) {
                            classIds.add(d.priceClassReferenceId());
                        }
                        if (d.baggageDetailsReferenceId() != null) {
                            baggageIds.add(d.baggageDetailsReferenceId());
                        }
                    });
        }
        Map<String, Offer> offers = new LinkedHashMap<>();
        offers.put(offerId, offer);
        return new Graph(subset(graph.segments(), segmentIds), journeys, subset(graph.priceClasses(), classIds),
                subset(graph.baggageDetails(), baggageIds), offers, graph.tripType());
    }

    private static <T> Map<String, T> subset(Map<String, T> all, Set<String> ids) {
        Map<String, T> subset = new LinkedHashMap<>();
        if (all != null) {
            ids.forEach(id -> {
                if (all.containsKey(id)) {
                    subset.put(id, all.get(id));
                }
            });
        }
        return subset;
    }

    /** Legacy {@code composePricing}: the total, in the order's currency and nothing negative. */
    private static Money checkedTotal(ReissueBooking booking, Graph graph) {
        Pricing pricing = pricingOf(graph);
        if (pricing == null) {
            return null;
        }
        String currency = booking.book().currency();
        if (currency != null && !currency.isBlank()) {
            for (Money figure : List.of(nonNull(pricing.totalPayable()), nonNull(pricing.additionalTotalBaseAmount()),
                    nonNull(pricing.supplierPenalty()), nonNull(pricing.additionalTotalTaxesAndFeesAmount()),
                    nonNull(pricing.changeFee()), nonNull(pricing.markup()))) {
                if (figure.currency() != null && !figure.currency().isBlank()
                        && !figure.currency().equalsIgnoreCase(currency)) {
                    throw new InternalServerException("reissue pricing is stated in " + figure.currency()
                            + " but the order is in " + currency);
                }
            }
        }
        for (Money figure : java.util.Arrays.asList(pricing.supplierPenalty(), pricing.changeFee(), pricing.markup(),
                pricing.totalPayable())) {
            BigDecimal amount = figure == null ? null : figure.amount();
            if (amount != null && amount.signum() < 0) {
                throw new InternalServerException("reissue pricing must not be negative");
            }
        }
        return pricing.totalPayable();
    }

    private static Money nonNull(Money money) {
        return money == null ? new Money(null, null) : money;
    }

    static Pricing pricingOf(Graph graph) {
        Offer offer = single(graph);
        return offer == null ? null : offer.reissuePricing();
    }

    static Offer single(Graph graph) {
        return graph == null || graph.offers() == null || graph.offers().isEmpty() ? null
                : graph.offers().values().iterator().next();
    }

    // ---------------------------------------------------------------- reprice

    /**
     * Legacy {@code repricedOffer}: the supplier's current price for the held offer, priced by the current rules. The
     * hold keeps the search's {@code responseId} and {@code offerId}; the new pair travels on the repriced offer.
     */
    Graph repriced(ReissueGuards.Context context, HeldOffer held, ReissueActor actor) {
        ReissueBooking booking = context.booking();
        SupplierAccount account = search.supplierAccount(booking);
        if (held.responseId() == null || held.responseId().isBlank() || held.selectedOfferId() == null
                || held.selectedOfferId().isBlank()) {
            throw new ConflictException(ReissueMessages.NO_JOURNEY_STATE_TO_REPRICE);
        }
        Answer<ReissueWire.RepriceResponse> answer = client.call(account, CoreServiceReissueClient.REPRICE_PATH,
                config -> new ReissueWire.RepriceRequest(config.provider(), config.credential(),
                        held.selectedOfferId(), held.responseId()),
                ReissueWire.RepriceResponse.class, true, actor.correlationId());
        if (!answer.ok()) {
            if (answer.is(CoreServiceReissueClient.NO_EXCHANGE_OPTIONS_AVAILABLE)) {
                throw new ConflictException(ReissueMessages.OFFER_NO_LONGER_AVAILABLE);
            }
            throw ReissueSearchService.refusal(answer, new ConflictException(ReissueMessages.HELD_OFFER_EXPIRED));
        }
        Graph repriced;
        try {
            repriced = mapper.reprice(answer.body(), booking, account, actor.currency());
        } catch (ReissueOfferMapper.Unmappable e) {
            log.warn("[ReissueHoldService][repriced] booking={} answer not mapped: {}", booking.bookingRef(),
                    e.getMessage());
            throw new ConflictException(ReissueMessages.CORE_GENERIC_ERROR);
        }
        repriced = pricer.priced(ReissuePricer.withNegativeMarkup(repriced, actor.currency()), actor);
        Pricing pricing = pricingOf(repriced);
        if (pricing == null || pricing.totalPayable() == null || pricing.totalPayable().amount() == null) {
            ReissueWire.Offer selected = answer.body() == null ? null : answer.body().selectedOffer();
            if (selected != null && selected.offerId() != null && !selected.offerId().isBlank()) {
                throw new ConflictException(repriced.offers().isEmpty() ? ReissueMessages.OFFER_NO_LONGER_AVAILABLE
                        : ReissueMessages.OFFER_INCOMPLETE);
            }
            throw new ServiceUnavailableException(ReissueMessages.SUPPLIER_CALL_FAILED);
        }
        if (!ReissueSearchService.matchesBookedItinerary(repriced, single(repriced), booking)) {
            throw new ConflictException(ReissueMessages.OFFER_INCOMPLETE);
        }
        return repriced;
    }
}

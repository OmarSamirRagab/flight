package com.odeysys.common.reissue.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.client.CoreServiceReissueClient.Answer;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.SearchContext;
import com.odeysys.common.reissue.dto.ReissueGraph.SearchResponse;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code POST /v2/reissue/{bookingRef}/search}: legacy {@code ReissueAppServiceImpl.search} with
 * {@code ReissueSupplierGateway.search}. Asks the supplier for exchange offers, prices them and opens the session;
 * changes nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueSearchService {

    private final ReissueGuards guards;
    private final ReissueSearchMetadata searchMetadata;
    private final CoreServiceReissueClient client;
    private final ReissueOfferMapper mapper;
    private final ReissuePricer pricer;
    private final ReissueSession session;
    private final ReissueHoldStore store;

    public SearchResponse search(String bookingRef, ReissueSearchRequest request, ReissueActor actor) {
        log.info("[ReissueSearchService][search] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        ReissueBooking booking = context.booking();
        if (request.metadata() == null || request.metadata().isBlank()) {
            throw new BadRequestException(ReissueMessages.SEARCH_METADATA_REQUIRED);
        }
        ReissueSearchMetadata.Context searchContext = searchMetadata.read(request.metadata(), bookingRef)
                .orElseThrow(() -> new BadRequestException(ReissueMessages.INVALID_SEARCH_METADATA));
        ReissueSearchValidator.validate(request, booking, searchContext.allJourneysRequired(),
                searchContext.allPassengersRequired());
        if (!context.supplierCapable()) {
            throw new ConflictException(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        }
        SupplierAccount account = supplierAccount(booking);
        String pnr = booking.supplierLocator();
        if (pnr == null) {
            throw new ConflictException(ReissueMessages.NO_SUPPLIER_LOCATOR);
        }
        List<ReissueWire.SearchCriteria> legs = ReissueSearchValidator.legs(request, booking);
        Answer<ReissueWire.ReshopResponse> answer = client.call(account, CoreServiceReissueClient.RESHOP_PATH,
                config -> new ReissueWire.ReshopRequest(config.provider(), config.credential(), legs,
                        searchContext.responseId()), ReissueWire.ReshopResponse.class, true, actor.correlationId());
        if (!answer.ok()) {
            if (answer.is(CoreServiceReissueClient.NO_EXCHANGE_OPTIONS_AVAILABLE)) {
                log.info("[ReissueSearchService][search] booking={} outcome=NO_OFFERS", bookingRef);
                return new SearchResponse(null, null, null, null, new LinkedHashMap<>(), null, null, null);
            }
            throw refusal(answer, new BadRequestException(ReissueMessages.INVALID_SEARCH_METADATA));
        }
        Graph graph;
        try {
            graph = mapper.reshop(answer.body(), booking, account, actor.currency());
        } catch (ReissueOfferMapper.Unmappable e) {
            log.warn("[ReissueSearchService][search] booking={} answer not mapped: {}", bookingRef, e.getMessage());
            throw new ConflictException(ReissueMessages.CORE_GENERIC_ERROR);
        }
        graph = pricer.priced(ReissuePricer.withNegativeMarkup(graph, actor.currency()), actor);
        if (graph.offers().isEmpty() && supplierOffers(answer.body()) > 0) {
            throw new ConflictException(ReissueMessages.NO_USABLE_OFFERS);
        }
        SearchContext notices = notices(graph, booking);
        Long limit = null;
        if (!graph.offers().isEmpty()) {
            limit = ReissueSession.limitSeconds(answer.body().searchResultsLiveTime());
            long expiresAt = ReissueSession.now() + limit;
            Map<String, Offer> signed = new LinkedHashMap<>();
            graph.offers().forEach((id, offer) -> signed.put(id, offer.metadata() == null ? offer
                    : offer.withMetadata(session.sign(offer.metadata(), bookingRef,
                    ReissuePricer.fareMeta(offer.reissuePricing()), expiresAt))));
            graph = graph.withOffers(signed);
            // Cache-offer holds the offer as priced here, not the copy the browser sends back.
            store.saveSearch(bookingRef, actor.userId(), graph, limit);
        }
        log.info("[ReissueSearchService][search] booking={} outcome={}", bookingRef,
                graph.offers().isEmpty() ? "NO_OFFERS" : "OFFERS:" + graph.offers().size());
        return SearchResponse.of(ReissuePricer.foldIntoBase(graph), limit, notices);
    }

    /** The booking's credential, while the agency still has it and it can reissue. */
    SupplierAccount supplierAccount(ReissueBooking booking) {
        SupplierAccount account = guards.account(booking).orElseThrow(() ->
                new ConflictException(ReissueMessages.NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION));
        if (!ReissueSuppliers.autoReissueAllowed(account.supplierName())) {
            throw new ConflictException(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        }
        return account;
    }

    /** Legacy gateway: a refusal or a stale context, else the failure's text, as a 409. */
    static RuntimeException refusal(Answer<?> answer, RuntimeException staleContext) {
        if (answer.is(CoreServiceReissueClient.SUPPLIER_REJECTED_EXCHANGE)
                || answer.is(CoreServiceReissueClient.EXCHANGE_NOT_PERMITTED)) {
            return new ConflictException(answer.refusalText() != null ? answer.refusalText()
                    : ReissueMessages.SUPPLIER_SAYS_NOT_ELIGIBLE);
        }
        if (answer.is(CoreServiceReissueClient.EXCHANGE_CONTEXT_EXPIRED)
                || answer.is(CoreServiceReissueClient.INVALID_EXCHANGE_CONTEXT)) {
            return staleContext;
        }
        return new ConflictException(answer.reason());
    }

    private static long supplierOffers(ReissueWire.ReshopResponse body) {
        return body == null || body.offers() == null ? 0 : body.offers().stream()
                .filter(o -> o != null && o.offerId() != null && !o.offerId().isBlank()).count();
    }

    /** Offers whose journeys differ from the booking's, and offers without an amount to pay. */
    static SearchContext notices(Graph graph, ReissueBooking booking) {
        boolean partial = false;
        boolean unpriced = false;
        for (Offer offer : graph.offers().values()) {
            partial |= !matchesBookedItinerary(graph, offer, booking);
            unpriced |= offer.reissuePricing() == null || offer.reissuePricing().totalPayable() == null
                    || offer.reissuePricing().totalPayable().amount() == null;
        }
        List<String> notices = new ArrayList<>();
        if (partial) {
            notices.add(ReissueMessages.NOTICE_CHANGED_JOURNEYS_ONLY);
        }
        if (unpriced) {
            notices.add(ReissueMessages.NOTICE_AMOUNT_NOT_SHOWN);
        }
        return notices.isEmpty() ? null : new SearchContext(notices);
    }

    /** A reissue replaces journeys one for one, so the offer carries as many journeys as the booking. */
    static boolean matchesBookedItinerary(Graph graph, Offer offer, ReissueBooking booking) {
        int booked = booking.journeySequences().size();
        return booked == 0 || ReissuePricer.journeysOf(offer, graph).size() == booked;
    }
}

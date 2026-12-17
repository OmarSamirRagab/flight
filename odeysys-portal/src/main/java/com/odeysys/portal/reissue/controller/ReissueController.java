package com.odeysys.portal.reissue.controller;

import com.odeysys.common.reissue.dto.ReissueEligibilityResponse;
import com.odeysys.common.reissue.dto.ReissueFareResponse;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueReviewResponse;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.service.ReissueEligibilityService;
import com.odeysys.common.reissue.service.ReissueHoldService;
import com.odeysys.common.reissue.service.ReissueReviewService;
import com.odeysys.common.reissue.service.ReissueSearchService;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndPayResponse;
import com.odeysys.portal.reissue.service.ReissueBookPortalService;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Automated flight reissue: legacy portal {@code ReissueController}, same paths. Book changes a ticket and moves money
 * and the other steps call the supplier, so the whole controller has its own switch, off by default.
 */
@RestController
@RequestMapping("/v2/reissue")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "odeysys.portal.reissue.enabled", havingValue = "true")
public class ReissueController {

    /** Legacy {@code Constants.HEADER_FLIGHT_TOKEN}: the hold token, as on the booking steps. */
    static final String FLIGHT_TOKEN_HEADER = "FlightToken";

    private final ReissueEligibilityService eligibility;
    private final ReissueSearchService search;
    private final ReissueHoldService holds;
    private final ReissueReviewService review;
    private final ReissueBookPortalService books;

    @GetMapping("/{bookingRef}/eligibility")
    public ReissueEligibilityResponse eligibility(@AuthenticationPrincipal PortalSessionUser user,
                                                  @PathVariable("bookingRef") String bookingRef) {
        return eligibility.eligibility(bookingRef, actor(user));
    }

    @PostMapping("/{bookingRef}/search")
    public ReissueGraph.SearchResponse search(@AuthenticationPrincipal PortalSessionUser user,
                                              @PathVariable("bookingRef") String bookingRef,
                                              @Valid @RequestBody ReissueSearchRequest request) {
        return search.search(bookingRef, request, actor(user));
    }

    /** Holds the selected offer; a flagged offer is repriced first. Answers the price and the hold token. */
    @PostMapping("/{bookingRef}/cache-offer")
    public ReissueFareResponse.Hold cacheOffer(@AuthenticationPrincipal PortalSessionUser user,
                                               @PathVariable("bookingRef") String bookingRef,
                                               @RequestBody ReissueGraph.Graph request) {
        return holds.cacheOffer(bookingRef, request, actor(user));
    }

    @GetMapping("/{bookingRef}/fare-confirmation")
    public ReissueFareResponse.Check fareConfirmation(
            @AuthenticationPrincipal PortalSessionUser user, @PathVariable("bookingRef") String bookingRef,
            @RequestHeader(FLIGHT_TOKEN_HEADER) String flightToken) {
        return holds.fareConfirmation(bookingRef, flightToken, actor(user));
    }

    /** The booking beside the held offer, and the passengers; calls no supplier. */
    @GetMapping("/{bookingRef}/review")
    public ReissueReviewResponse review(@AuthenticationPrincipal PortalSessionUser user,
                                        @PathVariable("bookingRef") String bookingRef,
                                        @RequestHeader(FLIGHT_TOKEN_HEADER) String flightToken) {
        return review.review(bookingRef, flightToken, actor(user));
    }

    /**
     * Places the reissue: pays and has the airline exchange the tickets. The hold token travels in the
     * {@code FlightToken} header; the body carries only the payment method and the e-mail flag.
     */
    @PostMapping("/{bookingRef}/book")
    public BookAndPayResponse book(@AuthenticationPrincipal PortalSessionUser user,
                                   @PathVariable("bookingRef") String bookingRef,
                                   @RequestHeader(FLIGHT_TOKEN_HEADER) String flightToken,
                                   @RequestBody(required = false) ReissueBookPortalService.PayRequest request,
                                   HttpSession session) {
        return books.book(user, bookingRef, flightToken, request, actor(user), session.getId());
    }

    static ReissueActor actor(PortalSessionUser user) {
        return new ReissueActor(String.valueOf(user.getUserId()), user.getAgencyCode(), user.getAgencyId(),
                user.getBranchId(), user.getCountryId(), user.getAgencyCurrency(), user.getRoundUpStatus(),
                user.getActualDecimalCount(), user.getBookingFrom(), MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}

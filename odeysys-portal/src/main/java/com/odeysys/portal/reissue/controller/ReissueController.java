package com.odeysys.portal.reissue.controller;

import com.odeysys.common.reissue.dto.ReissueEligibilityResponse;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.service.ReissueEligibilityService;
import com.odeysys.common.reissue.service.ReissueSearchService;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.portal.auth.model.PortalSessionUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    private final ReissueEligibilityService eligibility;
    private final ReissueSearchService search;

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

    static ReissueActor actor(PortalSessionUser user) {
        return new ReissueActor(String.valueOf(user.getUserId()), user.getAgencyCode(), user.getAgencyId(),
                user.getBranchId(), user.getCountryId(), user.getAgencyCurrency(), user.getRoundUpStatus(),
                user.getActualDecimalCount(), user.getBookingFrom(), MDC.get(CorrelationIdFilter.MDC_KEY));
    }
}

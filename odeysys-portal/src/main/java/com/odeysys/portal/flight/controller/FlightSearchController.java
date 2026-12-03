package com.odeysys.portal.flight.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.dto.FlightWidgetAirport;
import com.odeysys.portal.flight.dto.PreferAirline;
import com.odeysys.portal.flight.dto.SearchRequest;
import com.odeysys.portal.flight.dto.SearchResponse;
import com.odeysys.portal.flight.dto.UpsellingRequest;
import com.odeysys.portal.flight.dto.UpsellingResponse;
import com.odeysys.portal.flight.service.FlightLookupService;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.flight.service.FlightUpsellPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Flight search page; same paths as legacy {@code com.tt.odeysysportal.v2.search.FlightSearchController}.
 */
@RestController
@RequestMapping("/Booking2/flight-search")
@RequiredArgsConstructor
public class FlightSearchController {

    private final FlightLookupService lookups;
    private final FlightSearchPortalService searchService;
    private final FlightUpsellPortalService upsellService;

    @GetMapping("/flight-airports")
    public List<FlightWidgetAirport> airports(@AuthenticationPrincipal PortalSessionUser user,
                                                               @RequestParam String search) {
        return lookups.airports(search, Integer.parseInt(user.getCountryId()));
    }

    @GetMapping("/preferred-airline")
    public List<PreferAirline> preferredAirline(@RequestParam String airlineName,
                                                                 @RequestParam Integer includeLCC) {
        return lookups.preferredAirlines(airlineName, includeLCC);
    }

    @PostMapping("/search")
    public SearchResponse search(@AuthenticationPrincipal PortalSessionUser user,
                                                  @RequestBody SearchRequest request) {
        return searchService.search(user, request);
    }

    @PostMapping("/get-upselling-flights")
    public UpsellingResponse upselling(@AuthenticationPrincipal PortalSessionUser user,
                                                        @RequestBody UpsellingRequest request) {
        return upsellService.upsell(user, request);
    }
}

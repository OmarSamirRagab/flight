package com.odeysys.portal.booking.service;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.service.BundleService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BundlesResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** Extras of a confirmed flight, behind the same checks as the passenger page (switch, product, token, owner). */
@Service
@RequiredArgsConstructor
public class AncillaryPortalService {

    private final PassengerDetailsPortalService passengerDetails;
    private final BundleService bundleService;

    public BundlesResponse bundles(PortalSessionUser user, String flightToken) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        return new BundlesResponse(bundleService.bundles(FlightSearchPortalService.searcher(user), flightToken.trim(),
                flight), user.getAgencyCurrency());
    }
}

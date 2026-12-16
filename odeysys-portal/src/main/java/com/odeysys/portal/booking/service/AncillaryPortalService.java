package com.odeysys.portal.booking.service;

import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.BundleService;
import com.odeysys.common.flight.service.SeatMapService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BundlesResponse;
import com.odeysys.portal.booking.dto.ExtrasRequest;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/** Extras of a confirmed flight, behind the same checks as the passenger page (switch, product, token, owner). */
@Service
@RequiredArgsConstructor
public class AncillaryPortalService {

    private final PassengerDetailsPortalService passengerDetails;
    private final BundleService bundleService;
    private final SeatMapService seatMapService;
    private final SelectedExtrasService selectedExtrasService;

    public BundlesResponse bundles(PortalSessionUser user, String flightToken) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        return new BundlesResponse(bundleService.bundles(FlightSearchPortalService.searcher(user), flightToken.trim(),
                flight), user.getAgencyCurrency());
    }

    public SeatMapResponse seatMap(PortalSessionUser user, String flightToken, ExtrasRequest request) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        List<PassengerData> passengers = passengers(request);
        return seatMapService.seatMap(FlightSearchPortalService.searcher(user), flightToken.trim(), flight,
                AddPaxPortalService.toInputs(passengers), selectedExtras(flightToken, passengers));
    }

    /** The extras chosen so far, signatures checked against the flight token. */
    public SelectedExtras selectedExtras(String flightToken, List<PassengerData> passengers) {
        return selectedExtrasService.select(flightToken.trim(), passengers.stream().filter(Objects::nonNull)
                .map(p -> new SelectedExtrasService.PassengerQuote(p.passengerType(), p.leadPassenger(),
                        p.passengerRefID(), p.flightServiceQuote())).toList());
    }

    private static List<PassengerData> passengers(ExtrasRequest request) {
        if (request == null || request.passengers() == null) {
            throw AddPaxPortalService.passengersRequired();
        }
        return request.passengers();
    }
}

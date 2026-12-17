package com.odeysys.portal.booking.service;

import com.odeysys.common.flight.dto.SeatMapResponse;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.AncillaryQuoteService;
import com.odeysys.common.flight.service.BundleService;
import com.odeysys.common.flight.service.SeatMapService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BundlesResponse;
import com.odeysys.portal.booking.dto.ExtrasRequest;
import com.odeysys.portal.booking.dto.PassengerData;
import com.odeysys.portal.booking.dto.SsrQuoteResponse;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Extras of a confirmed flight, behind the same checks as the passenger page (switch, product, token, owner). */
@Service
@RequiredArgsConstructor
public class AncillaryPortalService {

    private static final Integer INFANT = 3;

    private final PassengerDetailsPortalService passengerDetails;
    private final BundleService bundleService;
    private final SeatMapService seatMapService;
    private final AncillaryQuoteService ancillaryQuoteService;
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
                AddPaxPortalService.toInputs(passengers), selectedExtras(flightToken, flight, passengers));
    }

    public SsrQuoteResponse ssrQuote(PortalSessionUser user, String flightToken, ExtrasRequest request) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        List<PassengerData> passengers = passengers(request);
        List<PassengerInput> inputs = AddPaxPortalService.toInputs(passengers);
        AncillaryQuoteService.Quote quote = ancillaryQuoteService.quote(FlightSearchPortalService.searcher(user),
                flightToken.trim(), flight, inputs, selectedExtras(flightToken, flight, passengers));
        List<SsrQuoteResponse.Passenger> result = new ArrayList<>();
        for (int i = 0; i < passengers.size(); i++) {
            if (!Objects.equals(passengers.get(i).passengerType(), INFANT)) {
                result.add(passenger(passengers.get(i), inputs.get(i), quote.passengers().get(i)));
            }
        }
        return new SsrQuoteResponse(result, quote.offerId(), quote.responseId());
    }

    private static SsrQuoteResponse.Passenger passenger(PassengerData data, PassengerInput input,
                                                        AncillaryQuoteService.PassengerQuote quote) {
        SsrQuoteResponse.Phone phone = data.phone() == null ? null
                : new SsrQuoteResponse.Phone(number(input.phoneNumber()), data.phone().code());
        SsrQuoteResponse.Document document = input.document() == null ? null : new SsrQuoteResponse.Document(
                input.document().type(), input.document().id(), millis(input.document().expirationDate()));
        return new SsrQuoteResponse.Passenger(data.sequence() == null ? Integer.valueOf(0) : data.sequence(),
                data.passengerType(), data.title(), null, data.name(), data.leadPassenger(), millis(input.dob()),
                data.email(), phone, document, data.nationality(), data.selectedPassengerId(),
                data.ticketNumber() == null ? "" : data.ticketNumber(), null,
                quote.passengerRefId() == null ? data.passengerRefID() : quote.passengerRefId(), quote.quote());
    }

    /** Legacy read it back as an {@code int} and failed on numbers above 2147483647. */
    private static Long number(String phoneNumber) {
        try {
            return phoneNumber == null || phoneNumber.isBlank() ? null : Long.valueOf(phoneNumber);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long millis(LocalDate date) {
        return date == null ? null : date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private SelectedExtras selectedExtras(String flightToken, ConfirmedFlight flight,
                                          List<PassengerData> passengers) {
        return selectedExtrasService.select(flightToken.trim(), flight.offer().price().currency(), quotes(passengers));
    }

    /** What the passengers chose, as the browser sent it (see {@link SelectedExtrasService#select}). */
    static List<SelectedExtrasService.PassengerQuote> quotes(List<PassengerData> passengers) {
        return passengers.stream().filter(Objects::nonNull)
                .map(p -> new SelectedExtrasService.PassengerQuote(p.passengerType(), p.leadPassenger(),
                        p.passengerRefID(), p.flightServiceQuote())).toList();
    }

    private static List<PassengerData> passengers(ExtrasRequest request) {
        if (request == null || request.passengers() == null) {
            throw AddPaxPortalService.passengersRequired();
        }
        return request.passengers().stream().filter(Objects::nonNull).toList();
    }
}

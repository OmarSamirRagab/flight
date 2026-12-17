package com.odeysys.portal.booking.service;

import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.HoldBookingService;
import com.odeysys.common.flight.service.SelectedExtrasService;
import com.odeysys.common.flight.service.PassengerDetailsService;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookAndHoldRequest;
import com.odeysys.portal.booking.dto.BookAndHoldResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * {@code POST /v2/booking/save-book-and-hold}: the passenger page's flight checks (switch, product, token, owner), the
 * passengers read as add-pax reads them, then {@link HoldBookingService}.
 */
@Service
public class HoldBookingPortalService {

    private final PassengerDetailsPortalService passengerDetails;
    private final HoldBookingService holdService;
    private final SelectedExtrasService selectedExtrasService;
    private final String bookingRefPrefix;
    private final String instanceId;

    public HoldBookingPortalService(PassengerDetailsPortalService passengerDetails, HoldBookingService holdService,
                                    SelectedExtrasService selectedExtrasService,
                                    @Value("${odeysys.portal.booking-ref-prefix}") String bookingRefPrefix,
                                    @Value("${odeysys.instance-id}") String instanceId) {
        this.passengerDetails = passengerDetails;
        this.holdService = holdService;
        this.selectedExtrasService = selectedExtrasService;
        this.bookingRefPrefix = bookingRefPrefix;
        this.instanceId = instanceId;
    }

    public BookAndHoldResponse hold(PortalSessionUser user, String flightToken, BookAndHoldRequest request) {
        ConfirmedFlight flight = passengerDetails.load(user, flightToken);
        if (request == null || request.passengers() == null || request.passengers().isEmpty()) {
            throw AddPaxPortalService.passengersRequired();
        }
        SelectedExtras extras = selectedExtrasService.forBooking(flightToken.trim(), flight,
                AncillaryPortalService.quotes(request.passengers()));
        HoldBookingService.Held held = holdService.hold(flightToken.trim(), flight,
                AddPaxPortalService.toInputs(request.passengers()), request.sendBookingConfirmationEmail(),
                agent(user), ruleAgent(user), extras);
        return new BookAndHoldResponse(held.orderId(), held.bookingRef());
    }

    public BookingAgent agent(PortalSessionUser user) {
        return new BookingAgent(user.getUserId(), user.getAgencyCode(), user.getAgencyName(), user.getBranchCode(),
                user.getBranchName(), user.getAgentId(), user.getBranchId(), user.getCountryId(), user.getEmail(),
                Integer.parseInt(user.getAgentId()), Integer.parseInt(user.getBranchId()),
                MDC.get(CorrelationIdFilter.MDC_KEY), bookingRefPrefix, instanceId);
    }

    /** The hold rules do not read the payment methods (they decide the direct-booking button only). */
    private static PassengerDetailsService.Agent ruleAgent(PortalSessionUser user) {
        return new PassengerDetailsService.Agent(user.getAgencyCode(), user.getBranchCode(), user.getAgentId(),
                user.getBranchId(), user.getBookingFrom(), user.getEmail(), user.getPhoneNumber(), false);
    }
}

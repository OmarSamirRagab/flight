package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.client.CoreServiceReissueClient.Answer;
import com.odeysys.common.reissue.client.ReissueSuppliers;
import com.odeysys.common.reissue.client.ReissueWire;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse.Journey;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse.JourneysDetails;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse.Passenger;
import com.odeysys.common.reissue.dto.ReissueEligibilityResponse.PassengersDetails;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /v2/reissue/{bookingRef}/eligibility}: legacy {@code ReissueAppServiceImpl.eligibility} with
 * {@code ReissueSupplierGateway.eligibility} and {@code ReissueEligibilityMapper}. Asks the supplier, changes nothing.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueEligibilityService {

    /** All ticketed passengers are reissued together. */
    public static final boolean ALL_PASSENGERS_REQUIRED = true;
    private static final DateTimeFormatter CONTRACT_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final ReissueGuards guards;
    private final CoreServiceReissueClient client;
    private final ReissueSearchMetadata metadata;

    public ReissueEligibilityResponse eligibility(String bookingRef, ReissueActor actor) {
        log.info("[ReissueEligibilityService][eligibility] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        ReissueEligibilityResponse response = answer(context);
        log.info("[ReissueEligibilityService][eligibility] booking={} outcome={}", bookingRef,
                response.offerReissuable() ? "REISSUABLE" : "NOT_REISSUABLE: " + response.reason());
        return response;
    }

    private ReissueEligibilityResponse answer(ReissueGuards.Context context) {
        if (!context.supplierCapable()) {
            return ReissueEligibilityResponse.notReissuable(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        }
        ReissueBooking booking = context.booking();
        SupplierAccount account = guards.account(booking).orElse(null);
        if (account == null) {
            return ReissueEligibilityResponse.notReissuable(ReissueMessages.NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION);
        }
        String pnr = booking.supplierLocator();
        if (pnr == null) {
            return ReissueEligibilityResponse.notReissuable(ReissueMessages.NO_SUPPLIER_LOCATOR);
        }
        if (!ReissueSuppliers.autoReissueAllowed(account.supplierName())) {
            return ReissueEligibilityResponse.notReissuable(ReissueMessages.NOT_SUPPORTED_FOR_SUPPLIER);
        }
        Answer<ReissueWire.EligibilityResponse> answer = client.call(account,
                CoreServiceReissueClient.ELIGIBILITY_PATH, config -> new ReissueWire.EligibilityRequest(
                        config.provider(), config.credential(), pnr, booking.leadLastName(), booking.bookingToken()),
                ReissueWire.EligibilityResponse.class, true, context.actor().correlationId());
        if (!answer.ok()) {
            if (answer.is(CoreServiceReissueClient.SUPPLIER_REJECTED_EXCHANGE)
                    || answer.is(CoreServiceReissueClient.EXCHANGE_NOT_PERMITTED)) {
                return ReissueEligibilityResponse.notReissuable(answer.refusalText() != null
                        ? answer.refusalText() : ReissueMessages.SUPPLIER_SAYS_NOT_ELIGIBLE);
            }
            throw new ConflictException(answer.reason());
        }
        ReissueWire.EligibilityResponse body = answer.body();
        if (body == null || !body.changeable()) {
            return ReissueEligibilityResponse.notReissuable(ReissueMessages.SUPPLIER_SAYS_NOT_ELIGIBLE);
        }
        return new ReissueEligibilityResponse(true, null, booking.book().tripType(),
                journeys(booking, body.allSegmentsRequired()), passengers(booking),
                metadata.issue(booking.bookingRef(), body.allSegmentsRequired(), ALL_PASSENGERS_REQUIRED,
                        body.responseId()));
    }

    static JourneysDetails journeys(ReissueBooking booking, boolean allJourneysRequired) {
        Map<Integer, List<LegRow>> legs = booking.legsByJourney();
        List<Journey> journeys = new ArrayList<>();
        for (SegmentRow segment : booking.segments()) {
            journeys.add(new Journey(segment.segmentNo(), segment.origin(), segment.destination(),
                    segment.cabinClass(), ReissueBooking.firstLegDate(legs.get(segment.segmentNo()))
                    .map(CONTRACT_DATE::format).orElse(null)));
        }
        return new JourneysDetails(allJourneysRequired, journeys);
    }

    static PassengersDetails passengers(ReissueBooking booking) {
        Map<String, Integer> adults = booking.adultSequencesByName();
        List<Passenger> passengers = new ArrayList<>();
        for (PassengerRow passenger : booking.passengers()) {
            passengers.add(new Passenger(passenger.passengerNo(), ReissueBooking.fullName(passenger),
                    passenger.passengerType(), true, booking.ticketNumber(passenger.passengerNo()),
                    ReissueBooking.assignedTo(adults, passenger)));
        }
        return new PassengersDetails(ALL_PASSENGERS_REQUIRED, passengers);
    }
}

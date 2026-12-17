package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.ConfirmPassenger;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.Ssr;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository;
import com.odeysys.common.bookingdetails.repository.BookedPassengerRepository.PassengerName;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/** The passengers of one saved booking for the payment page: legacy {@code PaxDetailsImpl.getFlightDetails}. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookedPassengersService {

    private static final int MIN_DECIMALS = 2;

    private final BookedPassengerRepository repository;
    private final BookingDetailsRepository bookings;

    /** A journey of the shown offer with its flights, by the ids the page knows them by. */
    public record JourneyRef(String id, List<String> segmentIds) {}

    public record Result(List<PassengerName> passengers, PassengerInfo extras) {}

    /**
     * @param journeys      of the shown offer, in travel order; they tell which flight an extra belongs to
     * @param decimals      decimals of the agency's currency
     * @param roundUpStatus of the agency
     * @throws LegacyErrorModelException 401 the booking is unknown or another agency's
     */
    public Result load(String bookingRef, String agencyCode, List<JourneyRef> journeys, int decimals,
                       int roundUpStatus) {
        if (bookingRef == null || bookingRef.isBlank()) {
            return new Result(List.of(), new PassengerInfo(null, null, null, null));
        }
        FlightBookRow book = repository.orderId(bookingRef).map(bookings::flightBooks).orElse(List.of()).stream()
                .filter(b -> bookingRef.equalsIgnoreCase(b.bookingRefNo())).findFirst().orElse(null);
        if (book == null || book.agencyId() == null || !book.agencyId().equals(agencyCode)) {
            log.warn("[BookedPassengersService][load] agency={} refused booking={}", agencyCode, bookingRef);
            throw LegacyErrorModelException.unauthorized();
        }
        List<Integer> id = List.of(book.id());
        List<SsrRow> ssrs = bookings.ssrs(id);
        PassengerInfo info = BookingPassengerExtras.passengerInfo(book, bookings.segments(id), bookings.legs(id),
                bookings.passengers(id), bookings.paxSegments(id), ssrs, bookings.emds(id),
                ssrs.isEmpty() && roundUpStatus == 0 ? 0 : Math.max(MIN_DECIMALS, decimals), false);
        return new Result(repository.passengerNames(book.bookingRefNo()), withRefs(info, journeys));
    }

    private static PassengerInfo withRefs(PassengerInfo info, List<JourneyRef> journeys) {
        if (info.passengerInfoList() == null) {
            return info;
        }
        List<ConfirmPassenger> passengers = info.passengerInfoList().stream().map(p -> new ConfirmPassenger(
                p.passengerType(), p.title(), p.firstName(), p.lastName(), p.isLeadPassenger(),
                p.frequentlyFlyerNumber(), p.flightNoList(),
                p.passengerSSrList().stream().map(s -> withRefs(s, journeys)).toList(), p.paxSegmentList())).toList();
        return new PassengerInfo(info.bookingRefNo(), passengers, info.passengerSSrSummary(), info.baggageMap());
    }

    static Ssr withRefs(Ssr s, List<JourneyRef> journeys) {
        if (s.refSegmentNo() < 1 || s.refSegmentNo() > journeys.size()) {
            return s;
        }
        JourneyRef journey = journeys.get(s.refSegmentNo() - 1);
        String segment = s.refLegNo() < 1 || s.refLegNo() > journey.segmentIds().size() ? null
                : journey.segmentIds().get(s.refLegNo() - 1);
        return new Ssr(s.ssrType(), s.passengerNo(), s.description(), s.ssrCode(), s.ssrNo(), s.ssrAmount(),
                s.refSegmentNo(), s.refLegNo(), s.flightNo(), journey.id(), segment, s.emdInfo());
    }
}

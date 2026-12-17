package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueReviewResponse;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueHoldStore.HeldOffer;
import com.odeysys.common.reissue.repository.ReissueRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /v2/reissue/{bookingRef}/review}: legacy {@code ReissueAppServiceImpl.review}. The booking beside the
 * held offer; creates nothing and calls no supplier.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReissueReviewService {

    private static final List<DateTimeFormatter> DATES = List.of(DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"));

    private final ReissueGuards guards;
    private final ReissueHoldService holds;
    private final ReissueRepository repository;
    private final ReissueOfferMapper mapper;

    public ReissueReviewResponse review(String bookingRef, String token, ReissueActor actor) {
        log.info("[ReissueReviewService][review] booking={} user={} start", bookingRef, actor.userId());
        ReissueGuards.Context context = guards.guard(bookingRef, actor);
        HeldOffer held = holds.ownedHeldOffer(bookingRef, token, actor.userId());
        ReissueHoldService.heldTotal(held);
        ReissueBooking booking = context.booking();
        int bookId = booking.book().id();
        Graph current = ReissueBookedOffer.of(booking, new ReissueBookedOffer.Extras(repository.journeyExtras(bookId),
                repository.legEquipment(bookId), repository.invoiceExtras(bookId).orElse(null)),
                actor.roundUpStatus(), actor.decimals());
        current = current.withSegments(mapper.nameSegments(current.segments()));
        log.info("[ReissueReviewService][review] booking={} outcome=REVIEWED", bookingRef);
        return new ReissueReviewResponse(current, ReissuePricer.foldIntoBase(held.selectedOffer()),
                passengers(booking));
    }

    /** Legacy {@code ReissuePassengerMapper}: every passenger of the booking. */
    static List<ReissueReviewResponse.Passenger> passengers(ReissueBooking booking) {
        Map<String, Integer> adults = booking.adultSequencesByName();
        List<ReissueReviewResponse.Passenger> passengers = new ArrayList<>();
        for (PassengerRow p : booking.passengers()) {
            String mobile = p.mobileNo() == null ? null : p.mobileNo().trim();
            ReissueReviewResponse.Phone phone = mobile != null && !mobile.isEmpty() && mobile.length() <= 18
                    && mobile.chars().allMatch(Character::isDigit)
                    ? new ReissueReviewResponse.Phone(Long.parseLong(mobile), p.phoneCode()) : null;
            passengers.add(new ReissueReviewResponse.Passenger(p.passengerNo(), p.passengerType() + 1, p.title(),
                    ReissueBooking.assignedTo(adults, p),
                    new ReissueReviewResponse.Name(p.firstName(), p.lastName()), p.leadPassenger() == 1, date(p.dob()),
                    p.emailId(), phone, new ReissueReviewResponse.Document(p.identityType(), p.passportNo(),
                    date(p.passportExpiryDate())), null, p.nationality(), booking.ticketNumber(p.passengerNo())));
        }
        return passengers;
    }

    /** yyyy-MM-dd, else dd-MM-yyyy; null when neither. */
    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDate.parse(value.trim(), format);
            } catch (RuntimeException ignored) {
                // next format
            }
        }
        return null;
    }
}

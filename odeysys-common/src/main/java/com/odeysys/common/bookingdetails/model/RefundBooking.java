package com.odeysys.common.bookingdetails.model;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** A flight booking with everything a void or an online refund needs, read before the supplier is called. */
public record RefundBooking(FlightBookRow book, Money money, List<PassengerRow> passengers, List<SegmentRow> segments,
                            List<LegRow> legs, List<Ticket> tickets, List<InvoiceRow> invoices, List<SsrRow> extras) {

    /** {@code TT_TS_FB_PAX_SEG_BOOK_DETAIL.TICKET_BOOKING_STATUS} of a cancelled ticket. */
    public static final int CANCELLED = 8;

    /**
     * @param total           {@code TOTAL_FLIGHT_FARE}, in the booking currency
     * @param discount        {@code TOTAL_ODEYSYS_DISCOUNT}
     * @param exchangeRate    {@code CURR_EXCHANGE_RATE}: supplier currency to booking currency, may be null
     * @param supplierOrderId the supplier's order id ({@code NDC_RESPONSE_ID}, else {@code ResponseOrderID})
     */
    public record Money(BigDecimal total, BigDecimal discount, BigDecimal exchangeRate, String supplierOrderId) {}

    /**
     * A passenger's ticket on one journey. Each row carries the passenger's whole-itinerary fare and discount.
     *
     * @param fare     {@code PAX_FLIGHT_FARE}
     * @param saleFare {@code PAX_ODEYSYS_FARE}
     */
    public record Ticket(int segmentRefNo, int passengerNo, String ticketNo, String carrierCode, int status,
                         BigDecimal fare, BigDecimal discount, BigDecimal saleFare) {

        public boolean cancelled() {
            return status == CANCELLED;
        }

        public boolean hasNumber() {
            return ticketNo != null && !ticketNo.isBlank();
        }
    }

    public String bookingRef() {
        return book.bookingRefNo();
    }

    public Optional<PassengerRow> passenger(int passengerNo) {
        return passengers.stream().filter(p -> p.passengerNo() == passengerNo).findFirst();
    }

    /** Distinct, trimmed ticket numbers of a passenger in journey order. */
    public List<String> ticketNumbers(int passengerNo) {
        return tickets.stream().filter(t -> t.passengerNo() == passengerNo && t.hasNumber())
                .map(t -> t.ticketNo().trim()).distinct().toList();
    }

    public boolean isPartial(Collection<Integer> passengerNos) {
        return passengerNos.size() < book.noOfPassenger();
    }

    /** The surname some suppliers need to find the order: the lead passenger's, else the first one's. */
    public String leadLastName() {
        return passengers.stream().filter(p -> p.leadPassenger() == 1).findFirst()
                .or(() -> passengers.stream().findFirst()).map(PassengerRow::lastName).orElse(null);
    }

    public String supplierPnr() {
        return segments.isEmpty() ? null : segments.getFirst().spPnr();
    }

    public String airlinePnr() {
        return segments.isEmpty() ? null : segments.getFirst().airlinePnr();
    }

    /** The credential the ticket was issued with, 0 when not recorded. */
    public int credentialId() {
        return invoices.isEmpty() ? 0 : invoices.getFirst().credentialId();
    }

    public boolean belongsTo(String agencyCode) {
        return book.agencyId() != null && !book.agencyId().isBlank() && book.agencyId().equals(agencyCode);
    }
}

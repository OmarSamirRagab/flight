package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundBooking.Money;
import com.odeysys.common.bookingdetails.model.RefundBooking.Ticket;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.List;
import java.util.stream.IntStream;

/**
 * A booking of an adult (1), a child (2) and an infant (3) on two journeys: fares 1000, 700 and 100, an extra of 50,
 * discounts 30 and 20, exchange rate 2.
 */
public final class RefundFixtures {

    private RefundFixtures() {
    }

    /** @param statuses ticket status of passengers 1, 2, 3; booked (2) when left out */
    public static RefundBooking booking(String supplier, int... statuses) {
        int[] status = {2, 2, 2};
        System.arraycopy(statuses, 0, status, 0, statuses.length);
        FlightBookRow book = new FlightBookRow(5, "R1", "O1", "AGN1", "BRN1", "DXB", "CAI", 1, 3, 2, 0,
                "AED", null, new Timestamp(System.currentTimeMillis()), 9, supplier, false, null);
        List<Ticket> tickets = IntStream.rangeClosed(1, 2).boxed().flatMap(segment -> List.of(
                ticket(segment, 1, status[0], "1000", "30"), ticket(segment, 2, status[1], "700", "20"),
                ticket(segment, 3, status[2], "100", null)).stream()).toList();
        return new RefundBooking(book, new Money(amount("1800"), amount("50"), amount("2"), "SUP-ORDER"),
                List.of(passenger(1, 0), passenger(2, 1), passenger(3, 2)), List.of(segment(1), segment(2)),
                List.of(), tickets, List.of(new InvoiceRow(5, "INV", 12)),
                List.of(new SsrRow(5, 1, 1, 1, 1, "BAG", 0, 50, "Bag", "AED")));
    }

    private static Ticket ticket(int segment, int passenger, int status, String fare, String discount) {
        return new Ticket(segment, passenger, "176-000" + passenger, "EK", status, amount(fare),
                discount == null ? null : amount(discount), amount(fare));
    }

    private static PassengerRow passenger(int no, int type) {
        return new PassengerRow(5, "R1", no, 0, "First" + no, null, "Last" + no, 30, 0, type, no == 2 ? 1 : 0, null,
                null, null, null, null, null, null, null, 0, 0, 0, null);
    }

    private static SegmentRow segment(int no) {
        return new SegmentRow(5, no, "DXB", "CAI", null, "Y", 1, "AIRPNR", "SUPPNR", null, 2, 2, "EK", "EK");
    }

    public static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }
}

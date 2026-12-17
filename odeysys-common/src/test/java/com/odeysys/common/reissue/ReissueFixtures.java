package com.odeysys.common.reissue;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.reissue.model.ReissueActor;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueRepository.BookRow;

import java.util.List;
import java.util.Map;

/** A ticketed round trip CAI-DXB-CAI for one adult with an infant, PCC 12, and the agent of its agency. */
public final class ReissueFixtures {

    public static final String REF = "BK1";

    private ReissueFixtures() {
    }

    public static BookRow book(String supplier) {
        return new BookRow(7, REF, "ORD1", "AGN1", "BR1", 2, 0, supplier, 2, "EGP", "NA");
    }

    public static ReissueBooking booking(String supplier) {
        return booking(book(supplier), "PNR1");
    }

    public static ReissueBooking booking(BookRow book, String spPnr) {
        return new ReissueBooking(book, "TOKEN-1",
                List.of(segment(2, "DXB", "CAI", spPnr), segment(1, "CAI", "DXB", spPnr)),
                List.of(leg(1, 1, "CAI", "DXB", "2027-03-05"), leg(2, 1, "DXB", "CAI", "2027-3-9")),
                List.of(passenger(1, "Ali", "Hassan", 0, 1, null), passenger(2, "Baby", "Hassan", 2, 0, "Ali Hassan-")),
                List.of(new PaxSegmentRow(7, 1, 1, "0771234567890", 2, 100.0),
                        new PaxSegmentRow(7, 1, 2, " ", 2, 10.0),
                        new PaxSegmentRow(7, 2, 2, "0771234567891", 2, 10.0)),
                List.of(new InvoiceRow(7, "INV1", 12, 0, 0, 0, 3)));
    }

    public static SegmentRow segment(int no, String origin, String destination, String spPnr) {
        return new SegmentRow(7, no, origin, destination, null, "Y", 1, "AIRPNR", spPnr, "20K", 2, 1, "MS", "MS");
    }

    public static LegRow leg(int segmentNo, int order, String origin, String destination, String date) {
        return new LegRow(7, segmentNo, order, origin, destination, date, date, "10:00:00", "14:00:00", "MS",
                "911", null, null, "4h 0m", 0, "Y", "EgyptAir", "Economy");
    }

    public static PassengerRow passenger(int no, String first, String last, int type, int lead, String associated) {
        return new PassengerRow(7, REF, no, 1, first, null, last, 30, 1, type, lead, "100", "1990-01-01", "a@b.c",
                "P1", "2030-01-01", 0, "EG", associated, 5, 0, 0, "20");
    }

    public static ReissueActor actor() {
        return new ReissueActor("55", "AGN1", "AGNID", "BR1", "64", "EGP", 1, 2, 1, "corr-1");
    }

    public static SupplierAccount account(String supplier, String url) {
        return new SupplierAccount(3, supplier, 1, 12, "CRED12", "EGP", 0, 1000, 1000,
                Map.of("CORESERVICE_URL", url, "CORESERVICE_X_API_KEY", "k", "PCC_NAME", "EG"));
    }
}

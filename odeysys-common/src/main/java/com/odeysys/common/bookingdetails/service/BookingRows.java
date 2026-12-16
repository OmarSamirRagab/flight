package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;

import java.util.List;

/** One flight booking with the child rows its action rules read; the lists are never null. */
public record BookingRows(FlightBookRow book, List<SegmentRow> segments, List<LegRow> legs,
                          List<PaxSegmentRow> paxSegments, List<InvoiceRow> invoices) {

    /** The ticketing (else search) credential of the first invoice, 0 without one. */
    int credentialId() {
        return invoices.isEmpty() ? 0 : invoices.getFirst().credentialId();
    }
}

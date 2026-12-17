package com.odeysys.common.reissue.model;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.reissue.repository.ReissueRepository.BookRow;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The booking a reissue starts from, with the reissue facts legacy {@code ReissueBookingReader} read off it. Journeys
 * are {@code SEGMENT_NO}, passengers {@code PASSENGER_NO}; the lists are in legacy order and never null.
 */
public record ReissueBooking(BookRow book, String ndcResponseId, List<SegmentRow> segments, List<LegRow> legs,
                             List<PassengerRow> passengers, List<PaxSegmentRow> paxSegments,
                             List<InvoiceRow> invoices) {

    /** Written into the locator columns where there is no locator. */
    private static final String ABSENT = "NA";
    public static final int ADULT = 0;
    public static final int CHILD = 1;
    public static final int INFANT = 2;

    public ReissueBooking {
        segments = segments.stream().sorted(Comparator.comparingInt(SegmentRow::segmentNo)).toList();
        legs = List.copyOf(legs);
        passengers = List.copyOf(passengers);
        paxSegments = List.copyOf(paxSegments);
        invoices = List.copyOf(invoices);
    }

    public String bookingRef() {
        return book.bookingRefNo();
    }

    public Set<Integer> journeySequences() {
        Set<Integer> sequences = new LinkedHashSet<>();
        segments.forEach(s -> sequences.add(s.segmentNo()));
        return sequences;
    }

    public Set<Integer> passengerSequences() {
        Set<Integer> sequences = new LinkedHashSet<>();
        passengers.forEach(p -> sequences.add(p.passengerNo()));
        return sequences;
    }

    /** The ticketing PCC, else the search PCC, of the first invoice; 0 without one. */
    public int pccId() {
        return invoices.isEmpty() ? 0 : invoices.getFirst().credentialId();
    }

    /** The first non-blank ticket number of the passenger's rows, null when not ticketed. */
    public String ticketNumber(int passengerNo) {
        return paxSegments.stream().filter(p -> p.passengerNo() == passengerNo && p.ticketNo() != null
                        && !p.ticketNo().isBlank())
                .map(PaxSegmentRow::ticketNo).findFirst().orElse(null);
    }

    /** First, middle and last name, blanks skipped. */
    public static String fullName(PassengerRow passenger) {
        StringBuilder name = new StringBuilder();
        for (String part : new String[]{passenger.firstName(), passenger.middleName(), passenger.lastName()}) {
            if (part == null || part.isBlank()) {
                continue;
            }
            if (!name.isEmpty()) {
                name.append(' ');
            }
            name.append(part.trim());
        }
        return name.toString();
    }

    /** "First Last" of every adult to their passenger number. */
    public Map<String, Integer> adultSequencesByName() {
        Map<String, Integer> adults = new HashMap<>();
        passengers.stream().filter(p -> p.passengerType() == ADULT)
                .forEach(p -> adults.put(p.firstName() + " " + p.lastName(), p.passengerNo()));
        return adults;
    }

    /** The infant's adult: {@code ASSOICATED_TO} holds "First Last", sometimes with a {@code -} suffix. */
    public static Integer assignedTo(Map<String, Integer> adults, PassengerRow passenger) {
        String associatedTo = passenger.associatedTo();
        if (associatedTo == null || associatedTo.isBlank()) {
            return null;
        }
        return adults.get(associatedTo.split("-")[0]);
    }

    /** The lead passenger's last name, else the first adult's. */
    public String leadLastName() {
        return passengers.stream().filter(p -> p.leadPassenger() == 1).findFirst()
                .or(() -> passengers.stream().filter(p -> p.passengerType() == ADULT)
                        .min(Comparator.comparingInt(PassengerRow::passengerNo)))
                .map(PassengerRow::lastName).orElse(null);
    }

    /**
     * The locator the supplier knows the booking by: the service provider PNR, else the airline PNR. Segments that
     * disagree give none, since a wrong locator reads as "no such booking".
     */
    public String supplierLocator() {
        String provider = firstLocator(agreedLocator(true));
        return provider != null ? provider : firstLocator(agreedLocator(false));
    }

    /** {@code NDC_RESPONSE_ID}, else {@code RESPONSEORDERID}; null rather than blank or "NA". */
    public String bookingToken() {
        String token = usable(ndcResponseId);
        return token != null ? token : usable(book.responseOrderId());
    }

    /** Legs by journey, in leg order. */
    public Map<Integer, List<LegRow>> legsByJourney() {
        Map<Integer, List<LegRow>> byJourney = new LinkedHashMap<>();
        legs.stream().sorted(Comparator.comparingInt(LegRow::segmentRefNo).thenComparingInt(LegRow::legOrder))
                .forEach(l -> byJourney.computeIfAbsent(l.segmentRefNo(), k -> new java.util.ArrayList<>()).add(l));
        return byJourney;
    }

    /** The first leg's departure date as booked, empty when missing or unreadable. */
    public static Optional<LocalDate> firstLegDate(List<LegRow> legs) {
        if (legs == null || legs.isEmpty() || legs.getFirst().deptDate() == null
                || legs.getFirst().deptDate().isBlank()) {
            return Optional.empty();
        }
        String[] parts = legs.getFirst().deptDate().trim().split("-");
        try {
            // Older rows hold forms such as 2026-3-5.
            return Optional.of(LocalDate.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2].length() > 2 ? parts[2].substring(0, 2) : parts[2])));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private String agreedLocator(boolean serviceProvider) {
        String agreed = null;
        for (SegmentRow segment : segments) {
            String value = serviceProvider ? segment.spPnr() : segment.airlinePnr();
            if (value == null || value.isBlank() || ABSENT.equalsIgnoreCase(value.trim())) {
                continue;
            }
            String candidate = value.trim();
            if (agreed == null) {
                agreed = candidate;
            } else if (!agreed.equalsIgnoreCase(candidate)) {
                return null;
            }
        }
        return agreed;
    }

    private static String firstLocator(String agreed) {
        if (agreed == null) {
            return null;
        }
        for (String part : agreed.split(",")) {
            String candidate = part.trim();
            if (!candidate.isEmpty() && !ABSENT.equalsIgnoreCase(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static String usable(String value) {
        if (value == null || value.isBlank() || ABSENT.equalsIgnoreCase(value.trim())) {
            return null;
        }
        return value.trim();
    }
}

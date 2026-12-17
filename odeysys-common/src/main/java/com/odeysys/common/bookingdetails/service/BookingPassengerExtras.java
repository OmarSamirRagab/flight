package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.BaggageInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.ConfirmPassenger;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.EmdInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.PaxSegment;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.Ssr;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.SsrSummary;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.EmdRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The passengers of one booking with their extras: legacy {@code PassengerSSRUtil.preparePassengerSSRData}. */
final class BookingPassengerExtras {

    static final int BAGGAGE = 0;
    static final int MEAL = 1;
    static final int SEAT = 2;
    static final int BUNDLE = 3;
    static final int BUNDLE_FARE_CHARGE = 4;
    private static final int CANCELLED = 8;
    private static final Set<Integer> PARTLY_CANCELLED_OR_VOIDED = Set.of(9, 30);
    private static final int ROUND_TRIP = 2;

    private BookingPassengerExtras() {
    }

    /**
     * Legacy {@code filterLegsDataFromPassengerSsr}: a bundle is stored once per flight, only the one of the first
     * flight counts. The bundles move behind the other extras.
     */
    static List<SsrRow> withoutRepeatedBundles(List<SsrRow> ssrs) {
        return Stream.concat(ssrs.stream().filter(s -> s.ssrType() != BUNDLE),
                ssrs.stream().filter(s -> s.ssrType() == BUNDLE && s.legNo() == 1)).toList();
    }

    @SuppressWarnings("java:S107")
    static PassengerInfo passengerInfo(FlightBookRow book, List<SegmentRow> segments, List<LegRow> legs,
                                       List<PassengerRow> passengers, List<PaxSegmentRow> paxSegments,
                                       List<SsrRow> ssrs, List<EmdRow> emds) {
        return passengerInfo(book, segments, legs, passengers, paxSegments, ssrs, emds, 2, false);
    }

    /**
     * @param decimals         of the extras' totals
     * @param hideBaggagePrice leaves the currency and the amount out of the baggage text (e-ticket without prices)
     */
    @SuppressWarnings("java:S107")
    static PassengerInfo passengerInfo(FlightBookRow book, List<SegmentRow> segments, List<LegRow> legs,
                                       List<PassengerRow> passengers, List<PaxSegmentRow> paxSegments,
                                       List<SsrRow> ssrs, List<EmdRow> emds, int decimals, boolean hideBaggagePrice) {
        Map<String, List<EmdInfo>> emdsBySsr = emdsBySsr(emds);
        return new PassengerInfo(book.bookingRefNo(),
                passengers.isEmpty() ? null
                        : confirmPassengers(book, segments, legs, passengers, paxSegments, ssrs, emdsBySsr),
                summary(ssrs, decimals),
                baggage(book, segments, passengers, ssrs, emdsBySsr, hideBaggagePrice));
    }

    @SuppressWarnings("java:S107")
    private static List<ConfirmPassenger> confirmPassengers(FlightBookRow book, List<SegmentRow> segments,
                                                            List<LegRow> legs, List<PassengerRow> passengers,
                                                            List<PaxSegmentRow> paxSegments, List<SsrRow> ssrs,
                                                            Map<String, List<EmdInfo>> emdsBySsr) {
        Set<Integer> hidden = cancelledPassengers(book, segments, paxSegments);
        List<ConfirmPassenger> result = new ArrayList<>();
        for (PassengerRow p : passengers) {
            if (hidden.contains(p.passengerNo())) {
                continue;
            }
            List<PaxSegmentRow> own = paxSegments.stream().filter(s -> s.passengerNo() == p.passengerNo()).toList();
            List<Ssr> extras = ssrs.stream()
                    .filter(s -> s.passengerNo() == p.passengerNo() && s.ssrType() != BAGGAGE && s.ssrType() != BUNDLE)
                    .map(s -> ssr(s, legs, emdsBySsr)).toList();
            result.add(new ConfirmPassenger(p.passengerType(), p.title(), p.firstName(), p.lastName(),
                    p.leadPassenger(), frequentFlyer(own), own.isEmpty() ? null : flightNumbers(own, segments, legs),
                    extras, own.stream().map(s -> new PaxSegment(s.ticketNo(), s.passengerNo(), s.segmentRefNo()))
                            .toList()));
        }
        return result;
    }

    /** Passengers with a cancelled ticket, in a partly cancelled or voided booking without a cancelled journey. */
    private static Set<Integer> cancelledPassengers(FlightBookRow book, List<SegmentRow> segments,
                                                    List<PaxSegmentRow> paxSegments) {
        if (!PARTLY_CANCELLED_OR_VOIDED.contains(book.bookingStatus())
                || segments.stream().anyMatch(s -> s.bookingStatus() == CANCELLED)) {
            return Set.of();
        }
        return paxSegments.stream().filter(s -> s.ticketBookingStatus() == CANCELLED)
                .map(PaxSegmentRow::passengerNo).collect(Collectors.toSet());
    }

    private static Ssr ssr(SsrRow s, List<LegRow> legs, Map<String, List<EmdInfo>> emdsBySsr) {
        String flightNo = legs.stream()
                .filter(leg -> leg.segmentRefNo() == s.segmentRefNo() && leg.legOrder() == s.legNo())
                .findFirst().map(BookingPassengerExtras::flightNo).orElse(null);
        return new Ssr(s.ssrType(), s.passengerNo(), s.description(), s.ssrCode(), s.ssrNo(), s.ssrAmount(),
                s.segmentRefNo(), s.legNo(), flightNo, null, null, emdsOf(s, emdsBySsr));
    }

    private static List<String> flightNumbers(List<PaxSegmentRow> own, List<SegmentRow> segments, List<LegRow> legs) {
        Set<String> numbers = new LinkedHashSet<>();
        for (PaxSegmentRow pax : own) {
            for (SegmentRow segment : segments) {
                if (segment.segmentNo() == pax.segmentRefNo()) {
                    legs.stream().filter(leg -> leg.segmentRefNo() == segment.segmentNo())
                            .forEach(leg -> numbers.add(flightNo(leg)));
                }
            }
        }
        return List.copyOf(numbers);
    }

    private static String flightNo(LegRow leg) {
        return leg.airlineCode() + " " + leg.flightNo();
    }

    /** "{EK=123}" or "EK_123" becomes "EK - 123"; the first usable number wins, "" without one. */
    static String frequentFlyer(List<PaxSegmentRow> rows) {
        for (PaxSegmentRow row : rows) {
            String number = row.frequentFlyerNo();
            if (number == null || number.isBlank() || "{=}".equals(number)) {
                continue;
            }
            String[] parts = number.replace("{", "").replace("}", "").replace("=", ":").replace("_", ":").trim()
                    .split(":");
            if (parts.length >= 2) {
                return parts[0].trim() + " - " + parts[1].trim();
            }
        }
        return "";
    }

    private static SsrSummary summary(List<SsrRow> ssrs, int decimals) {
        return new SsrSummary(sum(ssrs, MEAL, decimals), sum(ssrs, BAGGAGE, decimals), sum(ssrs, SEAT, decimals), sum(ssrs, BUNDLE, decimals),
                sum(ssrs, BUNDLE_FARE_CHARGE, decimals));
    }

    private static BigDecimal sum(List<SsrRow> ssrs, int type, int decimals) {
        double total = 0;
        for (SsrRow ssr : ssrs) {
            if (ssr.ssrType() == type) {
                total += ssr.ssrAmount();
            }
        }
        return BigDecimal.valueOf(total).setScale(decimals, RoundingMode.HALF_UP);
    }

    /** Legacy {@code getBaggageMap}: the first baggage of each passenger on each journey, by "first last" name. */
    private static Map<String, List<BaggageInfo>> baggage(FlightBookRow book, List<SegmentRow> segments,
                                                          List<PassengerRow> passengers, List<SsrRow> ssrs,
                                                          Map<String, List<EmdInfo>> emdsBySsr,
                                                          boolean hidePrice) {
        Map<Integer, String> routes = new HashMap<>();
        segments.forEach(s -> routes.put(s.segmentNo(), s.origin() + "-" + s.destination()));
        Map<Integer, String> names = new HashMap<>();
        passengers.forEach(p -> names.put(p.passengerNo(), p.firstName() + " " + p.lastName()));
        Map<String, List<BaggageInfo>> result = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        for (SsrRow ssr : ssrs) {
            if (ssr.ssrType() != BAGGAGE || !seen.add(ssr.segmentRefNo() + "-" + ssr.passengerNo())) {
                continue;
            }
            String name = names.get(ssr.passengerNo());
            if (name == null) {
                continue;
            }
            boolean roundTrip = book.tripType() == ROUND_TRIP;
            result.computeIfAbsent(name, k -> new ArrayList<>()).add(new BaggageInfo(routes.get(ssr.segmentRefNo()),
                    baggageText(ssr, hidePrice), emdsOf(ssr, emdsBySsr), roundTrip && ssr.segmentRefNo() == 1,
                    roundTrip && ssr.segmentRefNo() == 2));
        }
        return result;
    }

    private static String baggageText(SsrRow ssr, boolean hidePrice) {
        String description = ssr.description() == null ? "" : ssr.description() + " ";
        return hidePrice ? description : description + (ssr.currency() == null ? "" : ssr.currency() + " ") + ssr.ssrAmount();
    }

    private static Map<String, List<EmdInfo>> emdsBySsr(List<EmdRow> emds) {
        return emds.stream().sorted(Comparator.comparingInt(EmdRow::segmentRefNo).thenComparingInt(EmdRow::legNo)
                        .thenComparingInt(EmdRow::ssrNo))
                .collect(Collectors.groupingBy(e -> e.passengerNo() + "_" + e.ssrNo(),
                        Collectors.mapping(e -> new EmdInfo(e.emdTicketNumber(), e.connectedTicketNumber()),
                                Collectors.toList())));
    }

    private static List<EmdInfo> emdsOf(SsrRow ssr, Map<String, List<EmdInfo>> emdsBySsr) {
        return emdsBySsr.getOrDefault(ssr.passengerNo() + "_" + ssr.ssrNo(), List.of());
    }
}

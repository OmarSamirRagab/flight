package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.ItineraryItem.AutoReissueHistory;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Refund;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.RefundPassenger;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CancellationRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.CancellationRuleRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRequestStatus;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundDetailsRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestPassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.RefundRequestRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.ReissueHistoryRow;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Refund parts of the booking-details page, as legacy {@code BookingDetailsMapper
 * .mapToFlightBookingDetailsRefundDtoList}, the passenger refund-status block of {@code getBookingDetails},
 * {@code applyRefundRequestStatus} and {@code ReissueHistoryService.autoReissueHistoryFor}.
 */
final class BookingRefunds {

    // legacy RefundStatus
    static final int REFUND_INITIATED = 1;
    static final int REFUNDED = 2;
    static final int REFUND_FAILED = 3;
    static final int PENDING_FOR_APPROVE = 6;
    static final int REJECTED = 7;
    static final int SUPPLIER_REFUNDED_SYSTEM_FAILED = 8;
    /** Legacy {@code MyBookingService.ITINERARY_REFUND_REQUEST_STATUSES}. */
    static final Set<Integer> ITINERARY_REQUEST_STATUSES = Set.of(PENDING_FOR_APPROVE, SUPPLIER_REFUNDED_SYSTEM_FAILED,
            REJECTED);
    /** Legacy {@code BookingStatus.CANCELLED}, here a passenger's ticket status. */
    static final int CANCELLED = 8;
    static final String ORIGINAL_BOOKING = "Original booking";
    static final String AUTO_REISSUE = "Auto Reissue";

    private BookingRefunds() {
    }

    // ---------------------------------------------------------------- refund list

    /**
     * Refunds of a booking, oldest first: online refunds from their automatic refund requests (newest first in
     * {@code requests}), then refunds recorded without a request grouped by credit note, leaving out the passengers
     * already shown through a request.
     */
    static List<Refund> refunds(RefundDetailsRow details, List<RefundRequestRow> requests,
                                Map<Integer, List<RefundRequestPassengerRow>> passengersByRequest,
                                Map<Integer, String> names) {
        Set<Integer> recordedPassengers = recordedRefundPassengers(details);
        List<Map.Entry<Timestamp, Refund>> dated = new ArrayList<>();
        Set<Integer> shownByRequest = new HashSet<>();
        for (RefundRequestRow request : requests) {
            List<RefundRequestPassengerRow> passengerRefunds =
                    passengersByRequest.getOrDefault(request.autoRefundId(), List.of());
            if (Objects.equals(request.status(), REJECTED) && !passengerRefunds.isEmpty()) {
                passengerRefunds = passengerRefunds.stream()
                        .filter(p -> !recordedPassengers.contains(p.passengerNo())).toList();
                if (passengerRefunds.isEmpty()) {
                    continue;
                }
            }
            List<Integer> passengerNos = passengerRefunds.stream().map(RefundRequestPassengerRow::passengerNo)
                    .filter(Objects::nonNull).distinct().toList();
            if (!rejectedOrFailed(request.status())) {
                shownByRequest.addAll(passengerNos);
            }
            dated.add(new AbstractMap.SimpleEntry<>(request.creationTime(),
                    requestRefund(request, passengerNos, passengerRefunds, names)));
        }
        dated.addAll(recordedRefunds(details, shownByRequest, names));
        return dated.stream()
                .sorted(Map.Entry.comparingByKey(Comparator.nullsLast(Comparator.naturalOrder())))
                .map(Map.Entry::getValue)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private static Refund requestRefund(RefundRequestRow request, List<Integer> passengerNos,
                                        List<RefundRequestPassengerRow> passengerRefunds, Map<Integer, String> names) {
        List<RefundPassenger> passengers = refundPassengers(passengerNos, names);
        if (Boolean.TRUE.equals(request.partialRefund())) {
            Map<Integer, Double> refundByPassenger =
                    sumByPassenger(passengerRefunds, RefundRequestPassengerRow::refundAmount);
            Map<Integer, Double> chargeByPassenger =
                    sumByPassenger(passengerRefunds, RefundRequestPassengerRow::cancellationChargeAmount);
            passengers = passengers.stream().map(p -> new RefundPassenger(p.passengerNo(), p.name(), p.initials(),
                    refundByPassenger.get(p.passengerNo()), chargeByPassenger.get(p.passengerNo()))).toList();
        }
        return new Refund(request.refundId(), request.status(),
                Objects.equals(request.status(), REJECTED) ? request.approvalRemarks() : null,
                toDouble(request.totalBookingAmount()), toDouble(request.totalCancellationAmount()),
                toDouble(request.totalRefundAmount()), new ArrayList<>(passengers));
    }

    private static List<Map.Entry<Timestamp, Refund>> recordedRefunds(RefundDetailsRow details,
                                                                      Set<Integer> shownByRequest,
                                                                      Map<Integer, String> names) {
        if (details == null || details.cancellations().isEmpty()) {
            return List.of();
        }
        Map<String, List<CancellationRow>> byCreditNote = details.cancellations().stream()
                .filter(c -> !shownByRequest.contains(c.passengerNo()))
                .collect(Collectors.groupingBy(c -> c.creditNoteNo() == null ? "" : c.creditNoteNo(),
                        LinkedHashMap::new, Collectors.toList()));
        List<Map.Entry<Timestamp, Refund>> refunds = new ArrayList<>();
        for (List<CancellationRow> cancellations : byCreditNote.values()) {
            List<Integer> passengerNos = cancellations.stream().map(CancellationRow::passengerNo)
                    .filter(Objects::nonNull).distinct().toList();
            Timestamp date = cancellations.stream().map(CancellationRow::creationTime).filter(Objects::nonNull)
                    .min(Comparator.naturalOrder()).orElse(null);
            refunds.add(new AbstractMap.SimpleEntry<>(date, new Refund(details.refundId(),
                    cancellations.getFirst().refundStatus(),
                    null,
                    sum(cancellations.stream().map(CancellationRow::refundAmount)),
                    sum(cancellations.stream().map(CancellationRow::cancellationCharges)),
                    sum(cancellations.stream().map(CancellationRow::totalRefundAmount)),
                    new ArrayList<>(refundPassengers(passengerNos, names)))));
        }
        return refunds;
    }

    private static List<RefundPassenger> refundPassengers(List<Integer> passengerNos, Map<Integer, String> names) {
        return passengerNos.stream().map(no -> {
            String name = names.get(no);
            return new RefundPassenger(no, name, initials(name), null, null);
        }).toList();
    }

    /** Passengers with a recorded refund that was not itself rejected or failed. */
    private static Set<Integer> recordedRefundPassengers(RefundDetailsRow details) {
        if (details == null) {
            return Set.of();
        }
        return details.cancellations().stream()
                .filter(c -> c.passengerNo() != null && !rejectedOrFailed(c.refundStatus()))
                .map(CancellationRow::passengerNo).collect(Collectors.toSet());
    }

    private static boolean rejectedOrFailed(Integer status) {
        return Objects.equals(status, REJECTED) || Objects.equals(status, REFUND_FAILED);
    }

    private static Map<Integer, Double> sumByPassenger(List<RefundRequestPassengerRow> rows,
                                                       Function<RefundRequestPassengerRow, BigDecimal> amount) {
        Map<Integer, Double> sums = new HashMap<>();
        rows.stream().filter(r -> r.passengerNo() != null && amount.apply(r) != null)
                .forEach(r -> sums.merge(r.passengerNo(), amount.apply(r).doubleValue(), Double::sum));
        return sums;
    }

    /** Legacy {@code getInitials}: first letter of the first and last word, upper case. */
    static String initials(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String[] words = name.trim().split("\\s+");
        String initials = words.length == 1 ? words[0].substring(0, 1)
                : words[0].substring(0, 1) + words[words.length - 1].substring(0, 1);
        return initials.toUpperCase(Locale.ROOT);
    }

    /** Legacy {@code getPassengerNames}: "first last" without blank parts, per passenger number. */
    static Map<Integer, String> passengerNames(List<Passenger> passengers) {
        Map<Integer, String> names = new HashMap<>();
        passengers.forEach(p -> names.put(p.passengerNo(), Stream.of(p.firstName(), p.lastName())
                .filter(part -> part != null && !part.isBlank()).collect(Collectors.joining(" "))));
        return names;
    }

    private static Double toDouble(BigDecimal amount) {
        return amount == null ? null : amount.doubleValue();
    }

    /** Sum of the non-null amounts, or null when all are null. */
    private static Double sum(Stream<Double> amounts) {
        return amounts.filter(Objects::nonNull).reduce(Double::sum).orElse(null);
    }

    // ---------------------------------------------------------------- passenger refund status

    /** With a recorded refund: each passenger's status and charge from the refund id's cancellation rows. */
    static List<Passenger> withRecordedRefund(List<Passenger> passengers, List<CancellationRow> cancellations) {
        return passengers.stream().map(p -> {
            CancellationRow own = cancellations.stream()
                    .filter(c -> Objects.equals(c.passengerNo(), p.passengerNo())).findFirst().orElse(null);
            Integer status = own == null ? null : own.refundStatus();
            Double charge = own == null ? null : own.cancellationCharges();
            return p.withRefund(p.bookingStatus() == CANCELLED && status == null ? REFUND_INITIATED : status, charge);
        }).toList();
    }

    /** Without a recorded refund: the country's cancellation-charge rule per passenger type, 0 without one. */
    static List<Passenger> withCancellationRule(List<Passenger> passengers, CancellationRuleRow rule) {
        Map<Integer, Double> charges = cancellationCharges(rule);
        return passengers.stream().map(p -> {
            Double charge = charges.get(p.passengerType());
            return p.withRefund(p.bookingStatus() == CANCELLED ? REFUND_INITIATED : null, charge != null ? charge : 0d);
        }).toList();
    }

    /**
     * Charge per passenger type (0 adult, 1 child, 2 infant). Levied by booking (1): the amount split in three with
     * three decimals, the rounding difference put on the infant.
     */
    static Map<Integer, Double> cancellationCharges(CancellationRuleRow rule) {
        Map<Integer, Double> charges = new HashMap<>();
        if (rule == null) {
            return charges;
        }
        if (Objects.equals(rule.leviedBy(), 1)) {
            if (rule.markupValue() == null) {
                return charges;
            }
            double value = rule.markupValue();
            double third = threeDecimals(value / 3);
            double infant = threeDecimals(third + threeDecimals(value - third * 3));
            charges.put(0, threeDecimals(value / 3));
            charges.put(1, threeDecimals(value / 3));
            charges.put(2, infant);
        } else {
            charges.put(0, rule.markupValue());
            charges.put(1, rule.markupValueChild());
            charges.put(2, rule.markupValueInfant());
        }
        return charges;
    }

    /** Legacy {@code Double.parseDouble(new DecimalFormat("#.000").format(value))}. */
    static double threeDecimals(double value) {
        return Double.parseDouble(new DecimalFormat("#.000", DecimalFormatSymbols.getInstance(Locale.US))
                .format(value));
    }

    /**
     * Legacy {@code applyRefundRequestStatus}: the newest refund request's status of each passenger, when pending
     * approval, rejected or refunded at the supplier only, replaces any status but "refunded".
     */
    static List<Passenger> withRequestStatus(List<Passenger> passengers, List<PassengerRequestStatus> rows) {
        Map<Integer, Integer> latest = new HashMap<>();
        rows.stream().filter(r -> r.passengerNo() != null && r.status() != null)
                .forEach(r -> latest.putIfAbsent(r.passengerNo(), r.status()));
        latest.values().removeIf(status -> !ITINERARY_REQUEST_STATUSES.contains(status));
        return passengers.stream().map(p -> latest.containsKey(p.passengerNo())
                        && !Objects.equals(p.refundStatus(), REFUNDED)
                        ? p.withRefund(latest.get(p.passengerNo()), p.cancellationCharge()) : p)
                .toList();
    }

    // ---------------------------------------------------------------- auto reissue history

    /** Legacy {@code autoReissueHistoryFor}: empty unless the chain has more than the booking itself. */
    static List<AutoReissueHistory> autoReissueHistory(String bookingRef, List<ReissueHistoryRow> rows) {
        if (rows.size() < 2) {
            return List.of();
        }
        List<AutoReissueHistory> history = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            ReissueHistoryRow row = rows.get(i);
            String name = (trim(row.firstName()) + " " + trim(row.lastName())).trim();
            String ticket = row.ticketNumber() == null ? null : row.ticketNumber().trim();
            history.add(new AutoReissueHistory(row.bookingRef(), row.orderId(), row.bookingStatus(),
                    row.bookingDate(), i == 0 ? ORIGINAL_BOOKING : AUTO_REISSUE,
                    Objects.equals(bookingRef, row.bookingRef()), name.isEmpty() ? null : name, row.origin(),
                    row.destination(), ticket == null || ticket.isEmpty() ? null : ticket, row.amount()));
        }
        return history;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}

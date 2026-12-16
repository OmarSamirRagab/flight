package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.Costing;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.CostingPayment;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.PassengerCosting;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AmountRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.Fares;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.InvoiceRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * The costing of one booking as the portal shows it: legacy {@code processPortalCosting}, i.e.
 * {@code MyBookingService.createCostingBeanList} followed by {@code calcCostingPaymentsPortal}. The additions keep the
 * legacy order, so that the unrounded totals carry the same floating-point value.
 */
final class BookingCosting {

    private static final int SSR_BUNDLE_FARE_CHARGE = 4;
    private static final int TO_BE_SETTLED = 3;
    private static final int SETTLEMENT_REQUEST = 4;
    private static final List<String> PASSENGER_TYPES = List.of("ADT", "CHD", "INF");

    private BookingCosting() {
    }

    /** @param ssrs the extras after {@link BookingPassengerExtras#withoutRepeatedBundles} */
    @SuppressWarnings("java:S107")
    static CostingPayment costing(FlightBookRow book, List<SegmentRow> segments, List<PassengerRow> passengers,
                                  List<PaxSegmentRow> paxSegments, List<InvoiceRow> invoices, List<SsrRow> ssrs,
                                  List<AmountRow> charges, List<AmountRow> discounts) {
        List<PassengerCosting> breakups = new ArrayList<>();
        int bookedCount = 0;
        for (int type = 0; type < PASSENGER_TYPES.size(); type++) {
            int passengerType = type;
            List<PassengerRow> ofType = passengers.stream().filter(p -> p.passengerType() == passengerType).toList();
            if (!ofType.isEmpty()) {
                breakups.add(breakup(ofType.size() + PASSENGER_TYPES.get(type), ofType, paxSegments,
                        invoices.isEmpty() ? null : invoices.getFirst(), book.noOfPassenger()));
                bookedCount += ofType.size();
            }
        }

        double booking = 0;
        double net = 0;
        double paidCharge = 0;
        double unpaidCharge = 0;
        for (AmountRow charge : charges) {
            double amount = value(charge.amount());
            booking += amount;
            net += amount;
            if (charge.paymentStatus() == TO_BE_SETTLED || charge.paymentStatus() == SETTLEMENT_REQUEST) {
                unpaidCharge += amount;
            } else {
                paidCharge += amount;
            }
        }
        double paid = paidCharge;
        double paidDiscount = 0;
        double unpaidDiscount = 0;
        for (AmountRow discount : discounts) {
            double amount = value(discount.amount());
            if (discount.paymentStatus() == SETTLEMENT_REQUEST) {
                unpaidDiscount += amount;
            } else {
                paidDiscount += amount;
            }
            booking -= amount;
            net -= amount;
            paid -= amount;
        }
        for (PassengerCosting breakup : breakups) {
            booking += breakup.totalAmount();
            paid += breakup.totalAmount();
            net = net + breakup.netBaseFare() + breakup.netTax();
        }
        double ssrAmount = 0;
        double bundleAmount = 0;
        int bundleServiceCharge = 0;
        for (SsrRow ssr : ssrs) {
            if (ssr.ssrType() == SSR_BUNDLE_FARE_CHARGE) {
                bundleAmount += ssr.ssrAmount();
                bundleServiceCharge = 1;
            } else {
                paid += ssr.ssrAmount();
                booking += ssr.ssrAmount();
                net += ssr.ssrAmount();
                ssrAmount += ssr.ssrAmount();
            }
        }
        return new CostingPayment(new Costing(book.bookingRefNo(), description(book.tripType(), segments),
                tripStartDate(book.tripType(), segments), bookedCount, round2(booking), round2(net), null, booking,
                net, paid, unpaidCharge, paidCharge, unpaidDiscount, paidDiscount, bundleAmount, bundleServiceCharge,
                breakups, ssrAmount), null);
    }

    /** Legacy {@code createBreakupListFlight}: only the first journey's rows carry the fare. */
    private static PassengerCosting breakup(String label, List<PassengerRow> passengers,
                                            List<PaxSegmentRow> paxSegments, InvoiceRow invoice, int noOfPassenger) {
        double agencyMarkup = 0;
        double onflyMarkup = 0;
        int markDownFlag = 0;
        if (invoice != null) {
            if (invoice.agencyMarkup() > 0 && noOfPassenger > 0) {
                agencyMarkup = invoice.agencyMarkup() / noOfPassenger;
            }
            if (invoice.agencyOnflyMarkup() > 0 && noOfPassenger > 0) {
                onflyMarkup = invoice.agencyOnflyMarkup() / noOfPassenger;
            }
            markDownFlag = invoice.branchMarkDownFlag();
        }
        double base = 0;
        double gross = 0;
        double tax = 0;
        double total = 0;
        for (PassengerRow passenger : passengers) {
            for (PaxSegmentRow row : paxSegments) {
                if (row.passengerNo() != passenger.passengerNo() || row.segmentRefNo() != 1) {
                    continue;
                }
                Fares fares = row.fares();
                double branchMarkup = value(fares.branchMarkup());
                base += value(fares.baseFare()) + value(fares.markup()) + value(fares.serviceCharge())
                        - value(fares.discount());
                gross += agencyMarkup + onflyMarkup + value(fares.baseFare()) + value(fares.markup())
                        + value(fares.serviceCharge()) - value(fares.discount());
                tax += value(fares.feeNTaxes());
                total += agencyMarkup + onflyMarkup + value(row.paxFare());
                if (markDownFlag == 1) {
                    total += branchMarkup;
                    base -= branchMarkup;
                } else if (markDownFlag == 0) {
                    base += branchMarkup;
                    gross += branchMarkup;
                }
            }
        }
        return new PassengerCosting(label, base, gross, tax, 0.0, total);
    }

    /** One way: the last journey; round trip: "A - B - A"; multi-city: all joined with " - "; null without journeys. */
    static String description(int tripType, List<SegmentRow> segments) {
        if (segments.isEmpty()) {
            return null;
        }
        List<String> parts = segments.stream().map(s -> s.origin() + " - " + s.destination()).toList();
        return switch (tripType) {
            case 1 -> parts.getLast();
            case 2 -> segments.size() == 1 ? parts.getFirst()
                    : parts.getFirst() + " - " + segments.get(1).destination();
            case 3 -> String.join(" - ", parts);
            default -> "";
        };
    }

    private static Timestamp tripStartDate(int tripType, List<SegmentRow> segments) {
        if (segments.isEmpty()) {
            return null;
        }
        return switch (tripType) {
            case 1 -> segments.getLast().travelDate();
            case 2, 3 -> segments.getFirst().travelDate();
            default -> null;
        };
    }

    private static double value(Double amount) {
        return amount == null ? 0 : amount;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}

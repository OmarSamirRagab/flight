package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PaxSegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.reissue.dto.ReissueGraph.Airport;
import com.odeysys.common.reissue.dto.ReissueGraph.Baggage;
import com.odeysys.common.reissue.dto.ReissueGraph.Carrier;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Journey;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.PassengerFare;
import com.odeysys.common.reissue.dto.ReissueGraph.PriceClass;
import com.odeysys.common.reissue.dto.ReissueGraph.PriceDetails;
import com.odeysys.common.reissue.dto.ReissueGraph.Segment;
import com.odeysys.common.reissue.dto.ReissueGraph.SegmentDetails;
import com.odeysys.common.reissue.model.ReissueBooking;
import com.odeysys.common.reissue.repository.ReissueRepository.InvoiceExtras;
import com.odeysys.common.reissue.repository.ReissueRepository.JourneyExtras;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The booking as it stands, the "before" side of the review: legacy {@code ReissueBookedOfferMapper},
 * {@code ReissueBookedDictionaries} and {@code ReissueBookedPricingMapper}. Each journey row is a journey and each leg
 * a flight; the price is the passengers' fares with the branch markup, without agency or agent markup.
 */
public final class ReissueBookedOffer {

    private static final String BOOKED_OFFER_ID = "booked";
    private static final String PRICE_CLASS = "booked-fare";
    private static final List<String> PAX_TYPES = List.of("ADT", "CHD", "INF");
    private static final Pattern DURATION = Pattern.compile("(\\d+)([hm])");

    private ReissueBookedOffer() {
    }

    /** Everything read from the database besides the booking rows. */
    public record Extras(Map<Integer, JourneyExtras> journeys, Map<String, String> equipment, InvoiceExtras invoice) {}

    /**
     * @param roundUpStatus legacy {@code roundUpStatus}: 0 rounds totals up to a whole unit
     * @param decimals      legacy {@code actualDecimalCount}
     */
    public static Graph of(ReissueBooking booking, Extras extras, int roundUpStatus, int decimals) {
        Map<String, PriceClass> priceClasses = new LinkedHashMap<>();
        String fareType = extras.invoice() == null ? null : trim(extras.invoice().fareType());
        if (fareType != null) {
            priceClasses.put(PRICE_CLASS, new PriceClass(null, fareType, null, null));
        }
        Set<String> paxTypes = new LinkedHashSet<>();
        booking.passengers().forEach(p -> {
            String type = paxType(p);
            if (type != null) {
                paxTypes.add(type);
            }
        });
        Map<String, Baggage> baggage = new LinkedHashMap<>();
        for (SegmentRow row : booking.segments()) {
            JourneyExtras journey = extras.journeys().get(row.segmentNo());
            for (String type : paxTypes) {
                String checkIn = journey == null ? null : trim(switch (type) {
                    case "CHD" -> journey.childCheckIn();
                    case "INF" -> journey.infantCheckIn();
                    default -> journey.adultCheckIn();
                });
                String carryOn = journey == null ? null : trim(switch (type) {
                    case "CHD" -> journey.childCabin();
                    case "INF" -> journey.infantCabin();
                    default -> journey.adultCabin();
                });
                if (checkIn != null || carryOn != null) {
                    baggage.put(row.segmentNo() + "-" + type, new Baggage(carryOn, checkIn));
                }
            }
        }
        Map<String, Segment> segments = new LinkedHashMap<>();
        Map<String, Journey> journeys = new LinkedHashMap<>();
        Map<String, Offer> offers = new LinkedHashMap<>();
        Graph graph = new Graph(segments, journeys, priceClasses, baggage, offers,
                ReissueOfferMapper.tripType(booking));
        if (booking.segments().isEmpty()) {
            return graph;
        }
        Map<Integer, List<LegRow>> legs = booking.legsByJourney();
        List<String> journeyIds = new ArrayList<>();
        for (SegmentRow row : booking.segments()) {
            List<LegRow> flights = legs.getOrDefault(row.segmentNo(), List.of());
            List<String> flightIds = new ArrayList<>();
            for (LegRow leg : flights) {
                String id = row.segmentNo() + "-" + leg.legOrder();
                segments.put(id, segment(leg, row, extras));
                flightIds.add(id);
            }
            journeys.put(String.valueOf(row.segmentNo()), new Journey(row.origin(), row.destination(),
                    Math.max(0, flights.size() - 1), flightIds, journeyCabin(row, flights)));
            journeyIds.add(String.valueOf(row.segmentNo()));
        }
        Fares fares = Fares.of(booking, extras.invoice());
        String currency = currency(booking, extras.invoice());
        offers.put(BOOKED_OFFER_ID, new Offer(journeyIds, breakdowns(booking, fares, currency, decimals,
                priceClasses.isEmpty() ? null : PRICE_CLASS, baggage, legs),
                priceDetails(fares, currency, roundUpStatus, decimals), null, null, null));
        return graph;
    }

    private static Segment segment(LegRow leg, SegmentRow row, Extras extras) {
        String operatingCode = trim(row.operatingCarrier());
        String operatingName = trim(leg.operatingCarrier());
        JourneyExtras journey = extras.journeys().get(row.segmentNo());
        return new Segment(airport(leg.origin()), airport(leg.destination()), dateTime(leg.deptDate(), leg.deptTime()),
                dateTime(leg.arrDate(), leg.arrTime()), trim(leg.deptTerminal()), trim(leg.arrTerminal()),
                minutes(leg.flightDuration()),
                operatingCode == null && operatingName == null ? null
                        : new Carrier(operatingCode == null ? null : operatingCode.toUpperCase(Locale.ROOT),
                        operatingName, null, null),
                carrier(leg.airlineCode(), trim(leg.flightNo())),
                carrier(journey == null ? null : journey.platingCarrier(), null),
                trim(extras.equipment().get(row.segmentNo() + "-" + leg.legOrder())), null);
    }

    private static String journeyCabin(SegmentRow row, List<LegRow> flights) {
        for (LegRow leg : flights) {
            String cabin = trim(leg.cabinClass());
            if (cabin != null) {
                return cabin;
            }
        }
        return cabinOf(row);
    }

    /** Legacy {@code FlightHelperUtil.cabinClassEval}, unknown as null. */
    private static String cabinOf(SegmentRow row) {
        return switch (row.cabinClass()) {
            case 1 -> "ECONOMY";
            case 2 -> "PREMIUM ECONOMY";
            case 3 -> "BUSINESS";
            case 4 -> "FIRST CLASS";
            default -> null;
        };
    }

    private static List<PassengerFare> breakdowns(ReissueBooking booking, Fares fares, String currency, int decimals,
                                                  String priceClass, Map<String, Baggage> baggage,
                                                  Map<Integer, List<LegRow>> legs) {
        Map<Integer, SegmentRow> rows = new HashMap<>();
        booking.segments().forEach(s -> rows.putIfAbsent(s.segmentNo(), s));
        List<PassengerFare> breakdowns = new ArrayList<>();
        for (String type : PAX_TYPES) {
            PaxFares pax = fares.byType.get(type);
            if (pax == null || pax.count == 0) {
                continue;
            }
            List<SegmentDetails> details = new ArrayList<>();
            for (Integer sequence : pax.journeys) {
                SegmentRow row = rows.get(sequence);
                List<LegRow> flights = legs.get(sequence);
                if (row == null || flights == null) {
                    continue;
                }
                String baggageRef = baggage.containsKey(sequence + "-" + type) ? sequence + "-" + type : null;
                for (LegRow leg : flights) {
                    String cabin = trim(leg.cabinClass());
                    details.add(new SegmentDetails(sequence + "-" + leg.legOrder(), priceClass, baggageRef,
                            cabin != null ? cabin : cabinOf(row), trim(leg.bookingClass())));
                }
            }
            double base = fares.paxBase(pax);
            breakdowns.add(new PassengerFare(type, pax.count, component(pax.taxes, currency, decimals),
                    component(base, currency, decimals), component(base - pax.discount, currency, decimals),
                    component(pax.discount, currency, decimals), component(pax.serviceCharge, currency, decimals),
                    details));
        }
        return breakdowns;
    }

    private static PriceDetails priceDetails(Fares fares, String currency, int roundUpStatus, int decimals) {
        double base = fares.totalBase();
        double taxes = fares.byType.values().stream().mapToDouble(p -> p.taxes).sum();
        double discount = fares.byType.values().stream().mapToDouble(p -> p.discount).sum();
        double serviceCharge = fares.byType.values().stream().mapToDouble(p -> p.serviceCharge).sum();
        double withoutRules = base + taxes;
        return new PriceDetails(component(taxes, currency, decimals), component(base, currency, decimals),
                component(discount, currency, decimals), component(serviceCharge, currency, decimals),
                component(withoutRules, currency, decimals), component(withoutRules - discount, currency, decimals),
                component(withoutRules + serviceCharge, currency, decimals),
                rounded(fares.billed(), currency, roundUpStatus, decimals), rounded(fares.billed(), currency, 0,
                decimals));
    }

    /** Legacy {@code createMoneyDto(amount, currency, 1, max(decimals, 2))}: half up. */
    private static Money component(double amount, String currency, int decimals) {
        return new Money(BigDecimal.valueOf(amount).setScale(Math.max(decimals, 2), RoundingMode.HALF_UP), currency);
    }

    /** Legacy {@code roundUpPrice}: up to a whole unit for status 0, else half up at the decimals. */
    private static Money rounded(double amount, String currency, int roundUpStatus, int decimals) {
        return new Money(roundUpStatus == 0 ? BigDecimal.valueOf(amount).setScale(0, RoundingMode.CEILING)
                : BigDecimal.valueOf(amount).setScale(decimals, RoundingMode.HALF_UP), currency);
    }

    private static final class PaxFares {
        private int count;
        private double base;
        private double taxes;
        private double markup;
        private double discount;
        private double serviceCharge;
        private double billed;
        private final Set<Integer> journeys = new LinkedHashSet<>();
    }

    /** The booking's money, each passenger counted once: the fare columns repeat on each journey. */
    private static final class Fares {
        private final Map<String, PaxFares> byType = new LinkedHashMap<>();
        private int totalPax;
        private double branchMarkup;
        private Double invoiceAmount;

        static Fares of(ReissueBooking booking, InvoiceExtras invoice) {
            Fares fares = new Fares();
            Map<Integer, String> types = new HashMap<>();
            booking.passengers().forEach(p -> {
                String type = paxType(p);
                if (type != null) {
                    types.put(p.passengerNo(), type);
                }
            });
            Set<Integer> counted = new HashSet<>();
            for (PaxSegmentRow row : booking.paxSegments()) {
                String type = types.get(row.passengerNo());
                if (type == null) {
                    continue;
                }
                PaxFares pax = fares.byType.computeIfAbsent(type, k -> new PaxFares());
                pax.journeys.add(row.segmentRefNo());
                if (!counted.add(row.passengerNo())) {
                    continue;
                }
                pax.count++;
                fares.totalPax++;
                pax.base += value(row.fares().baseFare());
                pax.taxes += value(row.fares().feeNTaxes());
                pax.markup += value(row.fares().markup());
                pax.discount += value(row.fares().discount());
                pax.serviceCharge += value(row.fares().serviceCharge());
                pax.billed += value(row.paxFare());
            }
            if (invoice != null) {
                fares.branchMarkup = value(invoice.branchMarkup());
                fares.invoiceAmount = invoice.agentAmountToReceive();
            }
            return fares;
        }

        double paxBase(PaxFares pax) {
            return pax.base + pax.markup + (totalPax == 0 ? 0d : (branchMarkup / totalPax) * pax.count);
        }

        double totalBase() {
            double base = 0d;
            for (PaxFares pax : byType.values()) {
                base += pax.base + pax.markup;
            }
            return base + branchMarkup;
        }

        double billed() {
            if (invoiceAmount != null) {
                return invoiceAmount;
            }
            return byType.values().stream().mapToDouble(p -> p.billed).sum();
        }

        private static double value(Double amount) {
            return amount == null ? 0d : amount;
        }
    }

    private static String currency(ReissueBooking booking, InvoiceExtras invoice) {
        String currency = trim(booking.book().currency());
        return currency != null || invoice == null ? currency : trim(invoice.currency());
    }

    static String paxType(PassengerRow passenger) {
        return switch (passenger.passengerType()) {
            case ReissueBooking.ADULT -> "ADT";
            case ReissueBooking.CHILD -> "CHD";
            case ReissueBooking.INFANT -> "INF";
            default -> null;
        };
    }

    private static Airport airport(String code) {
        return code == null || code.isBlank() ? null : new Airport(code.trim().toUpperCase(Locale.ROOT), null, null,
                null);
    }

    private static Carrier carrier(String code, String flightNumber) {
        return code == null || code.isBlank() ? null
                : new Carrier(code.trim().toUpperCase(Locale.ROOT), null, flightNumber, null);
    }

    /** ISO timestamp as legacy {@code LocalDateTime.toString()}; null when either part does not parse. */
    private static String dateTime(String date, String time) {
        if (date == null || date.isBlank() || time == null || time.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.of(LocalDate.parse(date.trim()), LocalTime.parse(time.trim())).toString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Legacy {@code CommonDateUtil.hoursToMin}: "2h 35m" in minutes, 0 when it does not parse. */
    static int minutes(String duration) {
        if (duration == null || duration.isBlank()) {
            return 0;
        }
        long minutes = 0;
        Matcher matcher = DURATION.matcher(duration.trim());
        while (matcher.find()) {
            long value = Long.parseLong(matcher.group(1));
            minutes += "h".equals(matcher.group(2)) ? value * 60 : value;
        }
        return (int) minutes;
    }

    private static String trim(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}

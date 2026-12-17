package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.PassengerRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.error.exception.InternalServerException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.HoldBookingRowsBuilder;
import com.odeysys.common.reissue.dto.ReissueGraph.Graph;
import com.odeysys.common.reissue.dto.ReissueGraph.Journey;
import com.odeysys.common.reissue.dto.ReissueGraph.Metadata;
import com.odeysys.common.reissue.dto.ReissueGraph.Money;
import com.odeysys.common.reissue.dto.ReissueGraph.Offer;
import com.odeysys.common.reissue.dto.ReissueGraph.PassengerFare;
import com.odeysys.common.reissue.dto.ReissueGraph.PaxPricing;
import com.odeysys.common.reissue.dto.ReissueGraph.PriceClass;
import com.odeysys.common.reissue.dto.ReissueGraph.Pricing;
import com.odeysys.common.reissue.dto.ReissueGraph.Segment;
import com.odeysys.common.reissue.dto.ReissueGraph.SegmentDetails;
import com.odeysys.common.reissue.model.ReissueBooking;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The new booking of a reissue, legacy {@code ReissueOfferToFlightOptionMapper} on top of the normal booking rows: the
 * itinerary is the held offer's, the passengers, PCC and supplier the booking's, and the money the price of the
 * change, not of a new ticket:
 * <ul>
 *   <li>base and tax are the supplier's differences, signed; the supplier's penalty is added to the tax;</li>
 *   <li>Odeysys's change fee is the service charge and the markup on negative components the markup; no discount,
 *       agency or agent markup; the booking's selling price is the total payable.</li>
 * </ul>
 * Writes nothing; an offer that cannot be mapped fails before anything is saved.
 */
public final class ReissueBookingRows {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final List<DateTimeFormatter> DATES = List.of(DATE, DateTimeFormatter.ofPattern("dd-MM-yyyy"));

    private ReissueBookingRows() {
    }

    /** @param tripHashes the new booking's hashes, taken only once the exchange is confirmed */
    public record Mapped(HoldBookingRows rows, List<String> tripHashes, LocalDate firstTravelDate,
                         List<PassengerInput> passengers) {}

    /** Everything around the money the rows need. */
    public record Context(BookingAgent agent, String orderId, String bookingRef, boolean sendEmail,
                          BigDecimal usdRate, BigDecimal supplierRate, String nationalityCountryId,
                          LocalDateTime now) {}

    public static Mapped map(Graph held, ReissueBooking booking, SupplierAccount account, Context ctx) {
        Offer offer = ReissueHoldService.single(held);
        Pricing pricing = offer == null ? null : offer.reissuePricing();
        if (pricing == null || pricing.totalPayable() == null || pricing.totalPayable().amount() == null) {
            throw new InternalServerException("reissue held offer has no price");
        }
        TripType trip = switch (held.tripType() == null ? "" : held.tripType()) {
            case "OneWay" -> TripType.ONE_WAY;
            case "RoundTrip" -> TripType.ROUND_TRIP;
            case "MultiCity" -> TripType.MULTI_CITY;
            default -> throw new InternalServerException("reissue held offer has no trip type");
        };
        List<FlightOffer.Journey> journeys = journeys(held, offer);
        if (journeys.size() != booking.journeySequences().size() || journeys.isEmpty()) {
            throw new InternalServerException("reissue offer carries " + journeys.size() + " journeys but the booking "
                    + "has " + booking.journeySequences().size());
        }
        List<PassengerInput> passengers = passengers(booking);
        int[] counts = new int[3];
        passengers.forEach(p -> counts[p.passengerType() - 1]++);
        FlightSearchQuery query = new FlightSearchQuery(trip, journeys.stream().map(j -> new FlightSearchQuery.Leg(
                j.origin(), j.destination(), j.segments().getFirst().departure().toLocalDate(), j.cabinClass(),
                List.of())).toList(), counts[0], counts[1], counts[2]);
        Metadata state = offer.metadata();
        FlightOffer flightOffer = new FlightOffer(booking.book().supplierName(), account.supplierType(),
                booking.pccId(), account.credential("display_name").or(() -> account.credential("displayname"))
                .orElse(null), journeys, paxFares(pricing), price(pricing, state, ctx), null, null, false,
                lcc(booking), new SupplierOfferState(null, null, null, state == null ? null : state.responseId(),
                state == null ? null : state.offerId(), offer.journeyReferenceIds()), agencyPricing(pricing));
        ConfirmedFlight flight = new ConfirmedFlight(ctx.agent().userId(), ctx.agent().agencyCode(), trip, false,
                UUID.randomUUID().toString(), BigDecimal.ZERO, query, flightOffer, null, null,
                ConfirmedOfferFlags.NONE, false, Instant.now());
        HoldBookingRows built = HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(flight, passengers,
                null, ctx.agent(), ctx.orderId(), ctx.bookingRef(), ctx.sendEmail(), ctx.usdRate(),
                ctx.supplierRate(), ctx.nationalityCountryId(), ctx.now(), SelectedExtras.NONE));
        built.book().put("IS_AUTO_REISSUE", 1);
        HoldBookingRows rows = new HoldBookingRows(built.orderId(), built.bookingRef(), built.order(),
                built.productRef(), built.customer(), built.book(), built.segments(), built.passengers(),
                built.paxSegments(), built.legs(), built.invoice(), built.taxBreakup(), built.passengerTravellers(),
                List.of(), built.journeys(), built.passengerKeys(), built.extras(), built.extrasTotal());
        return new Mapped(rows, built.tripHashes(), journeys.getFirst().segments().getFirst().departure()
                .toLocalDate(), passengers);
    }

    // ---------------------------------------------------------------- money

    private static List<FlightOffer.PaxFare> paxFares(Pricing pricing) {
        List<FlightOffer.PaxFare> fares = new ArrayList<>();
        for (PaxPricing row : rows(pricing)) {
            PaxType type = paxType(row.typeCode());
            if (type == null) {
                continue;
            }
            int count = Math.max(row.numberOfPassengers(), 1);
            List<FlightOffer.TaxItem> taxes = row.taxesAndFees() == null ? List.of() : row.taxesAndFees().stream()
                    .filter(t -> t != null && t.code() != null && !t.code().isBlank())
                    .map(t -> new FlightOffer.TaxItem(t.code(), amount(t.amount()).divide(BigDecimal.valueOf(count),
                            MathContext.DECIMAL64))).toList();
            fares.add(new FlightOffer.PaxFare(type, row.numberOfPassengers(), amount(row.additionalTotalBaseAmount()),
                    amount(row.additionalTotalTaxesAndFeesAmount()).add(amount(row.supplierPenalty())), taxes));
        }
        return fares;
    }

    private static FlightOffer.Price price(Pricing pricing, Metadata state, Context ctx) {
        BigDecimal base = amount(pricing.additionalTotalBaseAmount());
        BigDecimal taxes = amount(pricing.additionalTotalTaxesAndFeesAmount()).add(amount(pricing.supplierPenalty()));
        Pricing supplier = state == null || state.supplierPrices() == null ? null
                : state.supplierPrices().reissuePricing();
        Money supplierTotal = supplier == null ? null : supplier.totalPayable();
        String agencyCurrency = pricing.totalPayable().currency();
        String supplierCurrency = supplierTotal == null || supplierTotal.currency() == null ? agencyCurrency
                : supplierTotal.currency();
        Double rate = state == null || state.supplierPrices() == null ? null : state.supplierPrices().currencyRate();
        if (rate == null && agencyCurrency != null && !agencyCurrency.equalsIgnoreCase(supplierCurrency)) {
            // Legacy refused too: the invoice would be billed at a rate of 1.
            throw new InternalServerException("reissue supplier figures are in " + supplierCurrency
                    + " and the booking in " + agencyCurrency + " without a single exchange rate");
        }
        return new FlightOffer.Price(base, taxes, base.add(taxes), agencyCurrency,
                supplierTotal == null ? base.add(taxes) : amount(supplierTotal), supplierCurrency,
                rate == null ? BigDecimal.ONE : BigDecimal.valueOf(rate));
    }

    private static FlightOffer.Pricing agencyPricing(Pricing pricing) {
        Map<PaxType, FlightOffer.PaxCharges> perPax = new EnumMap<>(PaxType.class);
        for (PaxPricing row : rows(pricing)) {
            PaxType type = paxType(row.typeCode());
            if (type != null) {
                perPax.put(type, new FlightOffer.PaxCharges(amount(row.markup()), BigDecimal.ZERO,
                        amount(row.changeFee())));
            }
        }
        return new FlightOffer.Pricing(perPax, amount(pricing.markup()), BigDecimal.ZERO, amount(pricing.changeFee()),
                amount(pricing.totalPayable()), BigDecimal.ZERO, null);
    }

    private static List<PaxPricing> rows(Pricing pricing) {
        return pricing.passengerFareBreakdowns() == null ? List.of()
                : pricing.passengerFareBreakdowns().stream().filter(Objects::nonNull).toList();
    }

    private static PaxType paxType(String code) {
        String family = ReissuePricer.family(code);
        return family == null ? null : PaxType.valueOf(family);
    }

    private static BigDecimal amount(Money money) {
        return money == null || money.amount() == null ? BigDecimal.ZERO : money.amount();
    }

    // ---------------------------------------------------------------- itinerary

    private static List<FlightOffer.Journey> journeys(Graph graph, Offer offer) {
        List<FlightOffer.Journey> journeys = new ArrayList<>();
        for (Journey journey : ReissuePricer.journeysOf(offer, graph)) {
            Map<String, SegmentDetails> adultDetails = new HashMap<>();
            Map<PaxType, SegmentDetails> firstByType = new EnumMap<>(PaxType.class);
            if (offer.passengerFareBreakdowns() != null) {
                for (PassengerFare fare : offer.passengerFareBreakdowns()) {
                    PaxType type = fare == null ? null : paxType(fare.typeCode());
                    if (type == null || fare.segmentDetails() == null) {
                        continue;
                    }
                    for (SegmentDetails d : fare.segmentDetails()) {
                        if (d != null && journey.segmentReferenceIds().contains(d.segmentReferenceId())) {
                            firstByType.putIfAbsent(type, d);
                            if (type == PaxType.ADT) {
                                adultDetails.putIfAbsent(d.segmentReferenceId(), d);
                            }
                        }
                    }
                }
            }
            List<FlightOffer.Segment> segments = new ArrayList<>();
            for (String id : journey.segmentReferenceIds()) {
                Segment s = graph.segments() == null ? null : graph.segments().get(id);
                if (s == null) {
                    continue;
                }
                SegmentDetails d = adultDetails.get(id);
                PriceClass priceClass = d == null || d.priceClassReferenceId() == null || graph.priceClasses() == null
                        ? null : graph.priceClasses().get(d.priceClassReferenceId());
                String cabin = d == null ? null : d.cabinClass();
                segments.add(new FlightOffer.Segment(code(s.origin()), code(s.destination()),
                        dateTime(s.departureDateTime(), "departure of " + id),
                        dateTime(s.arrivalDateTime(), "arrival of " + id), s.departureTerminal(),
                        s.arrivalTerminal(), s.flightTimeInMinutes(),
                        s.marketingCarrier() == null ? null : s.marketingCarrier().code(),
                        s.marketingCarrier() == null ? null : s.marketingCarrier().flightNumber(),
                        s.operatingCarrier() == null ? null : s.operatingCarrier().code(),
                        s.operatingCarrier() == null ? null : s.operatingCarrier().flightNumber(), s.equipment(),
                        new FlightOffer.SegmentFare(cabin, d == null ? null : d.rbd(),
                                priceClass != null && priceClass.priceClassName() != null
                                        ? priceClass.priceClassName() : cabin)));
            }
            if (segments.isEmpty()) {
                throw new InternalServerException("reissue mapped no flights for a journey of the held offer");
            }
            SegmentDetails first = firstByType.get(PaxType.ADT);
            PriceClass priceClass = first == null || first.priceClassReferenceId() == null
                    || graph.priceClasses() == null ? null : graph.priceClasses().get(first.priceClassReferenceId());
            List<FlightOffer.Baggage> baggage = new ArrayList<>();
            firstByType.forEach((type, d) -> {
                var b = d.baggageDetailsReferenceId() == null || graph.baggageDetails() == null ? null
                        : graph.baggageDetails().get(d.baggageDetailsReferenceId());
                if (b != null) {
                    baggage.add(new FlightOffer.Baggage(type, b.checkInBaggage(), b.carryOnBaggage()));
                }
            });
            FlightOffer.Segment firstSegment = segments.getFirst();
            journeys.add(new FlightOffer.Journey(journey.origin(), journey.destination(), journey.numberOfStops(),
                    ReissueOfferMapper.offerCabin(offer, journey),
                    firstSegment.operatingCarrier() != null ? firstSegment.operatingCarrier()
                            : firstSegment.marketingCarrier(), segments,
                    new FlightOffer.JourneyFare(priceClass == null ? null : priceClass.priceClassName(),
                            priceClass == null ? null : priceClass.fareType(),
                            priceClass == null ? null : priceClass.rulesAndPenalties(), baggage)));
        }
        return journeys;
    }

    private static String code(com.odeysys.common.reissue.dto.ReissueGraph.Airport airport) {
        return airport == null ? null : airport.airportCode();
    }

    private static LocalDateTime dateTime(String value, String what) {
        if (value == null || value.length() < 16) {
            throw new InternalServerException("reissue held offer has no usable " + what);
        }
        try {
            return LocalDateTime.parse(value.length() > 19 ? value.substring(0, 19) : value);
        } catch (RuntimeException e) {
            throw new InternalServerException("reissue held offer has no usable " + what);
        }
    }

    /** The original's VENDOR_TYPE (0 = LCC), true when unknown. */
    private static boolean lcc(ReissueBooking booking) {
        return booking.segments().stream().findFirst().map(SegmentRow::vendorType).map(v -> v == 0).orElse(true);
    }

    // ---------------------------------------------------------------- passengers

    /** The booking's travellers, kept: a reissue changes the flights, not who flies. */
    static List<PassengerInput> passengers(ReissueBooking booking) {
        Map<String, Integer> adults = booking.adultSequencesByName();
        List<PassengerInput> inputs = new ArrayList<>();
        for (PassengerRow p : booking.passengers()) {
            if (p.passengerType() < 0 || p.passengerType() > 2) {
                throw new InternalServerException("reissue passenger " + p.passengerNo() + " has an unknown type");
            }
            String mobile = p.mobileNo() == null ? null : p.mobileNo().trim();
            inputs.add(new PassengerInput(p.passengerNo(), p.passengerType() + 1, p.title(),
                    ReissueBooking.assignedTo(adults, p), trim(p.firstName()), trim(p.lastName()), date(p.dob()),
                    p.emailId(), p.phoneCode(), mobile == null || mobile.isEmpty() ? null : mobile,
                    new PassengerInput.Document(p.identityType() == null ? 1 : p.identityType(), p.passportNo(),
                            date(p.passportExpiryDate())), p.nationality()));
        }
        if (inputs.isEmpty()) {
            throw new InternalServerException("reissue booking has no passengers");
        }
        return inputs;
    }

    private static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (DateTimeFormatter format : DATES) {
            try {
                return LocalDate.parse(value.trim().length() > 10 ? value.trim().substring(0, 10) : value.trim(),
                        format);
            } catch (RuntimeException ignored) {
                // next format
            }
        }
        return null;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}

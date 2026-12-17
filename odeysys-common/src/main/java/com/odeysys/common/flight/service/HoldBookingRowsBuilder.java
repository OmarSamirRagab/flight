package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.TripType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Computes the rows of a new hold booking from the server-side confirmed offer (never from client amounts): port of
 * legacy {@code FlightBookingHelper.processAgentDetail} (order, customer, product ref), {@code processFlightDetails},
 * {@code processFlightDetailsRoundTrip} and {@code processFlightDetailsForMultiCity} (booking and children) and
 * {@code BookingValidationUtil} (trip hashes), restricted to what an NDC integration offer can carry.
 *
 * <p>Legacy {@code FlightOption} / {@code FlightFare} values of an NDC offer, as its mapper filled them: every journey
 * option carried the WHOLE offer price ({@code MapPriceDetails} per option), totals and per passenger type amounts are
 * for all passengers of the type, fees were never set (0), and the pricing stage added markup, service charge,
 * discount, agency markup and the agent's on-the-fly markup. The chosen extras
 * ({@link ExtraRowsBuilder}) are added to the amounts legacy added them to. Branch markup is 0: legacy moved the on-the-fly markup to the branch only for
 * Galileo and Amadeus. Supplier-specific branches of the legacy code for suppliers that are not NDC integration
 * suppliers (AirCairo TPC rounding, Ethiopia, FlyEgypt, AirArabia cabin baggage) never apply.
 */
public final class HoldBookingRowsBuilder {

    static final String BOOKING_REF_INFIX = "-BR-F";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final MathContext MC = MathContext.DECIMAL64;

    private HoldBookingRowsBuilder() {
    }

    /**
     * @param passengers         as entered, in order (infants point to their adult by {@code assignedTo} sequence)
     * @param forcedEmail        legacy {@code handlePassengerEmailsOnEntryAllowance}: the agent's e-mail replaces every
     *                           passenger e-mail when passenger e-mail entry is off, else null
     * @param usdRate            agency currency to USD (legacy {@code USD_EXCHANGE_RATE}, 0 when unknown)
     * @param agencyToSupplierRoe agency currency to supplier currency (0 when unknown)
     * @param customerCountryId  {@code TT_COUNTRY.COUNTRY_ID} of the first passenger's nationality, or null
     * @param travellerIds       {@code TT_TS_PAX.ID} saved for each passenger (same order)
     */
    public record Input(ConfirmedFlight flight, List<PassengerInput> passengers, String forcedEmail,
                        BookingAgent agent, String orderId, String bookingRef, boolean sendEmail, BigDecimal usdRate,
                        BigDecimal agencyToSupplierRoe, String customerCountryId, LocalDateTime now,
                        SelectedExtras extras) {
    }

    /** Legacy {@code generateOrderId(agencyCode + agency3, branch3 + "ORD")} (branch user: the branch code), upper case. */
    public static String orderId(BookingAgent agent, String suffix) {
        String head = agent.agencyCode() != null ? agent.agencyCode() + first3(agent.agencyName()) : agent.branchCode();
        return (head + first3(agent.branchName()) + "ORD" + suffix).toUpperCase(Locale.ROOT);
    }

    /** Legacy {@code generateOrderId(booking.ref.pref, "-BR-F")}. */
    public static String bookingRef(String prefix, String suffix) {
        return prefix + BOOKING_REF_INFIX + suffix;
    }

    public static HoldBookingRows build(Input in) {
        ConfirmedFlight flight = in.flight();
        FlightOffer offer = flight.offer();
        Fare fare = Fare.of(flight);
        Timestamp now = Timestamp.valueOf(in.now());
        List<HoldBookingRows.ExtraRow> extraRows = ExtraRowsBuilder.build(in.bookingRef(), fare.currency,
                flight.tripType(), bookedJourneys(offer, flight.tripType()), in.extras());
        BigDecimal extras = in.extras().total(flight.query());
        BigDecimal savedExtras = extraRows.stream().map(r -> (BigDecimal) r.columns().get("SSR_AMOUNT"))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (savedExtras.compareTo(extras) != 0) {
            // What is saved must be what is charged (e.g. other passengers than the flight was confirmed for).
            throw new LegacyErrorModelException(400, SelectedExtrasService.MSG_INVALID_REQUEST);
        }
        BigDecimal actualExtras = actualExtras(in.extras(), fare.rate);
        BookingAgent agent = in.agent();
        // Legacy wrote String.valueOf(null) for a branch user's agency.
        String agencyId = String.valueOf(agent.agencyCode());
        String branchId = agent.branchCode();

        Map<String, Object> order = row();
        order.put("ORDER_ID", in.orderId());
        order.put("AGENCY_ID", agencyId);
        order.put("BRANCH_ID", branchId);
        order.put("ORDER_TYPE", 0);
        order.put("ORDER_STATUS", 0);
        order.put("ORDER_TOTAL", fare.odeysys.subtract(fare.discount).add(fare.agencyMarkup).add(fare.agentMarkup)
                .add(extras));
        order.put("ORDER_CURRENCY", fare.currency);
        order.put("CREATION_TIME", now);
        order.put("CREATED_BY", agent.userId());
        order.put("LAST_UPDATED_BY", agent.userId());
        order.put("LAST_MOD_TIME", now);
        order.put("PAYMENT_DUE_DATE", null);
        order.put("AGENT_BOOKING_STATUS", 1);
        order.put("PLACED_IN_QUEUE", 0);
        order.put("POS_OBJECT_ID", null);
        order.put("TRANSACTION_ID", null);
        order.put("LOCKED_STATUS", 0);
        order.put("ODEYSYS_BOOKING_STATUS", 0);
        order.put("LAST_LOCK_ACQUIRED_BY", 0);
        order.put("LAST_LOCK_ACQUIRED_DATE", null);
        order.put("AGENT_OR_MANAGER_ID", agent.userId());

        Map<String, Object> productRef = row();
        productRef.put("SEQUENCE", 1);
        productRef.put("ORDER_TYPE", 0);
        productRef.put("PRODUCT_TYPE", 0);
        // Legacy saveFlightBookingData set it right after saving the booking (updateAgentModal).
        productRef.put("BOOKING_REF_NO", in.bookingRef());
        productRef.put("TRANSACTION_ID", null);
        productRef.put("CREATION_TIME", now);
        productRef.put("LAST_MOD_TIME", null);
        productRef.put("BOOKED_FROM", 0);
        productRef.put("CREATED_BY", agent.userId());
        productRef.put("POS_OBJECT_ID", null);
        productRef.put("POS_TRANSACTION_ID", null);
        productRef.put("AGENT_BOOKING_STATUS", 0);
        productRef.put("TTHREE_BOOKING_STATUS", 0);
        productRef.put("LAST_UPDATED_BY", null);
        productRef.put("PRE_AGENT_BOOKING_STATUS", null);

        List<Pax> pax = paxOf(in.passengers(), in.forcedEmail());

        Pax lead = pax.getFirst();
        Map<String, Object> customer = row();
        customer.put("CUSTOMER_SEQ", 1);
        customer.put("TITLE", lead.titleCode());
        customer.put("FIRST_NAME", lead.in.firstName());
        customer.put("LAST_NAME", lead.in.lastName());
        customer.put("CUSTOMER_TYPE", 0);
        customer.put("TRAVELER_ID", null);
        customer.put("CORPORATE_ID", "");
        customer.put("COUNTRY", in.customerCountryId());
        customer.put("CITY", "");
        customer.put("MOBILE_NO", lead.in.phoneNumber());
        customer.put("EMAIL_ID", lead.email);
        customer.put("COMPANY_NAME", "");
        customer.put("CUSTOMER_REF_ID", null);
        customer.put("IDENTITY_NO", lead.documentId());
        customer.put("IDENTITY_TYPE", lead.identityType());
        customer.put("ADDRESS", "");

        TripType trip = flight.tripType();
        List<FlightOffer.Journey> journeys = bookedJourneys(offer, trip);
        FlightSearchQuery query = flight.query();

        BigDecimal agentAmt = fare.base.add(fare.tax).add(fare.markup).add(fare.serviceCharge).subtract(fare.discount)
                .add(extras);
        Map<String, Object> book = row();
        book.put("FB_BOOKING_REF_NO", in.bookingRef());
        book.put("ORDER_ID", in.orderId());
        book.put("AGENCY_ID", agencyId);
        book.put("BRANCH_ID", branchId);
        book.put("TRANSACTION_STATUS", 0);
        book.put("FARE_MISMATCH", flight.fareMismatch() ? 1 : 0);
        book.put("UPGRADED_BOOKING", 0);
        if (trip == TripType.MULTI_CITY) {
            book.put("ORIGIN", query.legs().getFirst().origin());
            book.put("DESTINATION", query.legs().getLast().destination());
        } else {
            book.put("ORIGIN", journeys.getFirst().segments().getFirst().origin());
            book.put("DESTINATION", journeys.getFirst().segments().getLast().destination());
        }
        book.put("TRIP_TYPE", switch (trip) {
            case ONE_WAY -> 1;
            case ROUND_TRIP -> 2;
            case MULTI_CITY -> 3;
        });
        book.put("NO_OF_SEGMENT", journeys.size());
        book.put("NO_OF_PASSENGER", query.totalPassengers());
        book.put("TRAVEL_AGENT_NAME", "");
        book.put("AGENCY_CLIENT_NAME", "");
        book.put("TOTAL_BASE_FARE", fare.base);
        book.put("TOTAL_FLIGHT_FARE", fare.total);
        book.put("TOTAL_ODEYSYS_MARKUP", fare.markup);
        book.put("TOTAL_FEE_N_TAXES", fare.tax);
        book.put("TOTAL_ODEYSYS_FARE", fare.odeysys.subtract(fare.discount));
        book.put("TOTAL_ODEYSYS_DISCOUNT", fare.discount);
        book.put("TOTAL_ODEYSYS_SERVICE_CHARGE", fare.serviceCharge);
        book.put("TOTAL_ODEYSYS_BSP_COMMISION", 0);
        book.put("ODEYSYS_BSP_COMMISSION_PER", 0);
        book.put("ODEYSYS_BSP_COMMISION_ON", 0);
        book.put("BOOKING_STATUS", 0);
        book.put("BOOKING_TYPE", 0);
        book.put("TOTAL_ODEYSYS_AGENCY_MARKUP", fare.agencyMarkup);
        book.put("TOTAL_ODEYSYS_AGENT_ONFLY_MARKUP", fare.agentMarkup);
        book.put("TOTAL_AGENT_AMT_TO_RECEIVE", agentAmt);
        book.put("TOTAL_SUPPLIER_AMT_TO_PAY", fare.base.add(fare.tax));
        book.put("TOTAL_ODEYSYS_STAFF_MARKDOWN", 0);
        book.put("TOTAL_AGENCY_INVOICE_AMT", agentAmt.add(fare.agencyMarkup).add(fare.agentMarkup));
        book.put("UCCF_TRANSACTION_CHARGE", 0);
        book.put("UCCF_TRANSACTION_ON", 0);
        book.put("CURRENCY", fare.currency);
        book.put("SUPPLIER_CURRENCY", fare.supplierCurrency);
        book.put("CURR_EXCHANGE_RATE", fare.rate);
        book.put("LAST_TICKETING_DATE", null);
        book.put("LAST_TICKETING_DATE_ZONE", null);
        book.put("CREATION_TIME", now);
        book.put("CREATED_BY", agent.userId());
        book.put("LAST_UPDATED_BY", agent.userId());
        book.put("LAST_MOD_TIME", now);
        book.put("IMPORT_PNR_CASE", 0);
        book.put("USD_EXCHANGE_RATE", "USD".equalsIgnoreCase(fare.currency) ? BigDecimal.ONE : in.usdRate());
        book.put("SUPPLIER_PAYMENT_MODE", 0);
        book.put("IS_MULTICARRIER", offer.multiCarrier() ? 1 : 0);
        book.put("AGENCY_TO_SUPPLIER_ROE", fare.currency != null && fare.currency.equalsIgnoreCase(fare.supplierCurrency)
                ? BigDecimal.ONE : in.agencyToSupplierRoe());
        book.put("SYNC_PNR_MODE", 0);
        book.put("IS_MARKDOWN_CASE", 0);
        book.put("LOGIN_ID", agent.userId());
        book.put("IS_AMENDMENT", 0);
        book.put("SUPPLIER_NAME", offer.supplierName());
        book.put("REFUND_AMOUNT", null);
        book.put("PENALTY_AMOUNT", null);
        book.put("AMENDMENT_PENALTY", null);
        book.put("EMAIL_NOTIFICATION", in.sendEmail() ? 1 : 0);
        book.put("ONLY_BAGGAGE_FARE", query.baggageFareOnly() ? 1 : 0);
        // Legacy isAutoTicketing() == false ? 1 : 0, never set for a hold.
        book.put("MANUAL_IMPORT_PRICING", 1);
        book.put("TOTAL_ODEYSYS_BRANCH_ONFLY_MARKUP", BigDecimal.ZERO);
        book.put("AUTO_TICKETING_DISABLED", 0);
        book.put("SPLIT_PNR_CASE", 0);
        book.put("IS_AUTO_REISSUE", 0);
        book.put("IS_TWO_ONE_WAY", 0);
        book.put("IS_FAILED_THEN_BOOKED", 0);
        book.put("IS_BOOKED_FROM_UPLIFT", 0);
        book.put("INSTANCE_ID", null);
        book.put("TOTAL_SURCHARGE_AMOUNT", 0);
        // Legacy set it for one way only: the search response id, else the booking cycle id.
        book.put("RESPONSEID", trip == TripType.ONE_WAY ? (offer.state() != null && offer.state().responseId() != null
                ? offer.state().responseId() : flight.bookingCycleId()) : null);
        book.put("RESPONSEORDERID", null);
        book.put("FLIGHT_DOC_URL", null);
        book.put("NDCWT_BOOKING_REFERENCE", null);

        List<Map<String, Object>> segments = new ArrayList<>();
        for (int s = 0; s < journeys.size(); s++) {
            segments.add(segment(in, fare, journeys.get(s), s + 1, trip, now));
        }

        List<Map<String, Object>> passengers = new ArrayList<>();
        List<Map<String, Object>> paxSegments = new ArrayList<>();
        LocalDate ageDate = journeys.getFirst().segments().getFirst().departure().toLocalDate();
        for (Pax p : pax) {
            passengers.add(passenger(in, p, pax, ageDate, trip, now));
            for (int s = 1; s <= journeys.size(); s++) {
                paxSegments.add(paxSegment(in, fare, p, s, now));
            }
        }

        List<Map<String, Object>> legs = new ArrayList<>();
        for (int s = 0; s < journeys.size(); s++) {
            List<FlightOffer.Segment> segs = journeys.get(s).segments();
            for (int l = 0; l < segs.size(); l++) {
                legs.add(leg(in.bookingRef(), segs.get(l), s + 1, l + 1, segs.size()));
            }
        }

        Map<String, Object> invoice = row();
        invoice.put("FB_BOOKING_REF_NO", in.bookingRef());
        invoice.put("VENDOR_SEQ", 1);
        invoice.put("VENDOR_TYPE", offer.lcc() ? 0 : 1);
        invoice.put("AIRLINE_CODE", journeys.getFirst().segments().getLast().marketingCarrier());
        invoice.put("BASE_FARE", fare.actualBase);
        invoice.put("FEE_N_TAXES", fare.actualTax);
        invoice.put("FLIGHT_FARE", fare.actualTotal.add(actualExtras));
        invoice.put("ODEYSYS_MARKUP", fare.markup);
        invoice.put("ODEYSYS_SERVICE_CHARGE", fare.serviceCharge);
        invoice.put("ODEYSYS_FARE", fare.odeysys.subtract(fare.discount).add(extras));
        invoice.put("ODEYSYS_DISCOUNT", fare.discount);
        invoice.put("ODEYSYS_BSP_COMMISION", 0);
        invoice.put("ODEYSYS_BSP_COMMISSION_PER", 0);
        invoice.put("ODEYSYS_BSP_COMMISION_ON", 0);
        invoice.put("ODEYSYS_BSP_COMMISION_CHILD", 0);
        invoice.put("ODEYSYS_BSP_COMMISSION_PER_CHILD", 0);
        invoice.put("ODEYSYS_BSP_COMMISION_ON_CHILD", 0);
        invoice.put("ODEYSYS_AGENCY_MARKUP", fare.agencyMarkup);
        invoice.put("ODEYSYS_AGENT_ONFLY_MARKUP", fare.agentMarkup);
        invoice.put("AGENT_AMT_TO_RECEIVE", agentAmt);
        invoice.put("SUPPLIER_AMT_TO_PAY", fare.actualTotal.add(actualExtras));
        invoice.put("ODEYSYS_STAFF_MARKDOWN", 0);
        invoice.put("AGENCY_INVOICE_AMT", agentAmt.add(fare.agencyMarkup).add(fare.agentMarkup));
        invoice.put("UCCF_TRANSACTION_CHARGE", 0);
        invoice.put("UCCF_TRANSACTION_ON", 0);
        invoice.put("SEARCH_PCC_ID", offer.credentialId());
        invoice.put("TICKETING_PCC_ID", 0);
        invoice.put("CURRENCY", fare.currency);
        invoice.put("LAST_UPDATED_BY", agent.userId());
        invoice.put("LAST_MOD_TIME", now);
        invoice.put("CREATED_BY", agent.userId());
        invoice.put("CREATION_TIME", now);
        invoice.put("TRANSACTION_ID", "0");
        invoice.put("SUPPLIER_APPROVAL_CODE", null);
        invoice.put("SSR_AMOUNT", actualExtras);
        invoice.put("INVOICE_TYPE", 0);
        invoice.put("FARE_TYPE", journeys.getFirst().fare() == null ? null : journeys.getFirst().fare().fareType());
        invoice.put("BRANCH_ONFLY_MARKUP", BigDecimal.ZERO);
        invoice.put("TT_BRANCH_ONFLY_MARKDOWN", 0);
        // Legacy multi-city never set it (a Double: NULL); one way and round trip the (0) agency commission.
        invoice.put("AGENCY_COMMISSION", trip == TripType.MULTI_CITY ? null : BigDecimal.ZERO);
        invoice.put("INVOICE_NUMBER", null);
        invoice.put("MANUAL_MARKUP", null);

        List<Map<String, Object>> taxes = taxBreakup(offer, fare.currency, trip == TripType.ROUND_TRIP ? 2 : 1);

        List<HoldBookingRows.Traveller> travellers = pax.stream().map(p -> new HoldBookingRows.Traveller(
                p.titleCode(), p.in.firstName(), p.in.lastName(), p.genderCode(), p.in.dob(), p.email,
                p.in.phoneCode(), p.in.phoneNumber(), p.in.nationality(),
                p.in.document() == null ? null : p.in.document().type(), p.documentId(),
                p.in.document() == null ? null : p.in.document().expirationDate())).toList();

        String legsKey = trip.label() + "|" + offer.journeys().stream().flatMap(j -> j.segments().stream())
                .map(s -> String.join(",", str(s.origin()).trim(), str(s.destination()).trim(),
                        s.departure().toLocalDate().toString(), s.departure().toLocalTime().format(TIME)))
                .collect(Collectors.joining("|"));
        List<String> hashes = pax.stream().map(p -> sha256(legsKey + "|" + String.join(",",
                str(p.in.firstName()).trim().toUpperCase(Locale.ROOT), str(p.in.lastName()).trim().toUpperCase(Locale.ROOT),
                str(p.passportNumber()).trim().toUpperCase(Locale.ROOT)))).toList();

        List<HoldBookingRows.JourneyKey> journeyKeys = journeys.stream().map(j -> {
            FlightOffer.Segment first = j.segments().getFirst();
            return new HoldBookingRows.JourneyKey(first.origin(), j.segments().getLast().destination(),
                    first.departure().toLocalDate().toString(), first.departure().toLocalTime().format(TIME));
        }).toList();
        List<HoldBookingRows.PassengerKey> passengerKeys = pax.stream().map(p -> new HoldBookingRows.PassengerKey(
                p.in.firstName(), p.in.lastName(), p.documentId())).toList();

        return new HoldBookingRows(in.orderId(), in.bookingRef(), order, productRef, customer, book, segments,
                passengers, paxSegments, legs, invoice, taxes, travellers, hashes, journeyKeys, passengerKeys, extraRows,
                extras);
    }

    /**
     * Baggage, meals and seats in the supplier currency (legacy {@code actualSsr*}; it lost the seats' amount). Bundles
     * are not in it, as legacy.
     */
    private static BigDecimal actualExtras(SelectedExtras extras, BigDecimal rate) {
        BigDecimal total = BigDecimal.ZERO;
        for (SelectedExtras.PassengerExtras p : extras.passengers()) {
            for (BaggageMeta bag : p.baggage()) {
                total = total.add(BigDecimal.valueOf(bag.actualAmount()));
            }
            for (MealMeta meal : p.meals()) {
                total = total.add(BigDecimal.valueOf(meal.actualMealCharge()));
            }
            for (SelectedSeat seat : p.seats()) {
                total = total.add(BigDecimal.valueOf(seat.price()).divide(rate, 2, RoundingMode.HALF_UP));
            }
        }
        return total;
    }

    /** One way: the first journey; round trip: the first and last (legacy onward / return options); multi-city: all. */
    static List<FlightOffer.Journey> bookedJourneys(FlightOffer offer, TripType trip) {
        return switch (trip) {
            case ONE_WAY -> List.of(offer.journeys().getFirst());
            case ROUND_TRIP -> List.of(offer.journeys().getFirst(), offer.journeys().getLast());
            case MULTI_CITY -> offer.journeys();
        };
    }

    private static Map<String, Object> segment(Input in, Fare fare, FlightOffer.Journey journey, int no, TripType trip,
                                               Timestamp now) {
        FlightSearchQuery query = in.flight().query();
        List<FlightOffer.Segment> segs = journey.segments();
        FlightOffer.Segment first = segs.getFirst();
        FlightOffer.JourneyFare jf = journey.fare();
        Map<String, Object> seg = row();
        seg.put("FB_BOOKING_REF_NO", in.bookingRef());
        seg.put("SEGMENT_NO", no);
        seg.put("SEGMENT_TRIP_TYPE", trip == TripType.ROUND_TRIP && no == 2 ? 1 : 0);
        seg.put("ORIGIN", first.origin());
        seg.put("DESTINATION", segs.getLast().destination());
        LocalDate travel = trip == TripType.ONE_WAY ? query.legs().getFirst().date()
                : query.legs().get(Math.min(no - 1, query.legs().size() - 1)).date();
        seg.put("TRAVEL_DATE", Timestamp.valueOf(travel.atStartOfDay()));
        seg.put("BOOKING_DATE", now);
        seg.put("BOOKING_CLASS", segs.size() == 1 ? str(rbd(first))
                : segs.stream().map(HoldBookingRowsBuilder::rbd).map(String::valueOf).collect(Collectors.joining(", ")));
        seg.put("BOOKING_STATUS", 0);
        seg.put("CABIN_CLASS", cabinType(journey.cabinClass()));
        seg.put("VENDOR_TYPE", in.flight().offer().lcc() ? 0 : 1);
        seg.put("BOOKER_ID", in.agent().userId());
        seg.put("BOOKER_CITY", trip == TripType.ONE_WAY ? "Egypt" : "Delhi");
        seg.put("BOOKER_COUNTRY", in.agent().countryId());
        // Round trip: the onward segment had "" PNRs and a null deal code (no corporate deal code on NDC offers).
        boolean onwardOfRoundTrip = trip == TripType.ROUND_TRIP && no == 1;
        seg.put("AIRLINE_PNR", onwardOfRoundTrip ? "" : null);
        seg.put("SP_PNR", onwardOfRoundTrip ? "" : null);
        FlightOffer.Baggage adult = baggage(jf, PaxType.ADT);
        FlightOffer.Baggage child = baggage(jf, PaxType.CHD);
        FlightOffer.Baggage infant = baggage(jf, PaxType.INF);
        boolean children = query.children() > 0;
        boolean infants = query.infants() > 0;
        seg.put("INCL_CHECKIN_BAG_ALLOWANCE", adult.checkIn());
        seg.put("CANCELLED_BY", 0);
        seg.put("CANCELLATION_DATE", null);
        seg.put("CANCELLATION_REMARK", null);
        seg.put("DEAL_CODE", onwardOfRoundTrip ? null : "");
        seg.put("QUEUE_PCC", "");
        seg.put("QUEUE_REF", "");
        seg.put("PLATING_CARRIER", journey.platingCarrier());
        seg.put("MARKETING_CARRIER", segs.getLast().marketingCarrier());
        seg.put("OPERATING_CARRIER", first.operatingCarrier() == null || first.operatingCarrier().isEmpty()
                ? segs.getLast().marketingCarrier() : first.operatingCarrier());
        seg.put("ADULT_BASE_FARE", fare.base(PaxType.ADT));
        seg.put("CHILD_BASE_FARE", fare.base(PaxType.CHD));
        seg.put("INFANT_BASE_FARE", fare.base(PaxType.INF));
        seg.put("ADULT_FEE_N_TAXES", fare.tax(PaxType.ADT));
        seg.put("CHILD_FEE_N_TAXES", fare.tax(PaxType.CHD));
        seg.put("INFANT_FEE_N_TAXES", fare.tax(PaxType.INF));
        seg.put("SSR_TOTAL_AMOUNT", 0);
        seg.put("FLIGHT_FARE", fare.total);
        seg.put("BASE_FARE", fare.base);
        seg.put("FEE_N_TAXES", fare.tax);
        seg.put("CURRENCY", fare.currency);
        seg.put("LAST_UPDATED_BY", in.agent().userId());
        seg.put("LAST_MOD_TIME", now);
        seg.put("TRANSACTION_ID", null);
        seg.put("CHILD_INCL_CHECKIN_BAG_ALLOWANCE", children ? child.checkIn() : null);
        seg.put("INFANT_INCL_CHECKIN_BAG_ALLOWANCE", infants ? infant.checkIn() : null);
        seg.put("JOURNEY_DURATION", String.valueOf(journeyMinutes(segs)));
        seg.put("ADULT_CABIN_BAGGAGE_ALLOWANCE", adult.carryOn());
        seg.put("CHILD_CABIN_BAGGAGE_ALLOWANCE", children ? child.carryOn() : null);
        seg.put("INFANT_CABIN_BAGGAGE_ALLOWANCE", infants ? infant.carryOn() : null);
        seg.put("JOURNEY_SELL_KEY", null);
        seg.put("FARE_SELL_KEY", null);
        seg.put("UNIVERSAL_RECORD_LOCATOR", null);
        seg.put("RESERVATION_RECORD_LOCATOR", null);
        seg.put("MANUAL_DEAL_CODE", null);
        return seg;
    }

    private static Map<String, Object> passenger(Input in, Pax p, List<Pax> all, LocalDate ageDate, TripType trip,
                                                 Timestamp now) {
        Map<String, Object> row = row();
        row.put("FB_BOOKING_REF_NO", in.bookingRef());
        row.put("PASSENGER_NO", p.no);
        row.put("TITLE", p.titleCode());
        row.put("FIRST_NAME", p.in.firstName());
        row.put("MIDDLE_NAME", "");
        row.put("LAST_NAME", p.in.lastName());
        row.put("AGE", p.in.dob() == null ? 0 : Period.between(p.in.dob(), ageDate).getYears());
        row.put("GENDER", p.genderCode());
        row.put("PASSENGER_TYPE", p.typeCode());
        row.put("LEAD_PASSENGER", p.no == 1 ? 1 : 0);
        row.put("MOBILE_NO", p.in.phoneNumber());
        row.put("DOB", p.in.dob() == null ? null : p.in.dob().toString());
        row.put("EMAIL_ID", p.email);
        row.put("PASSPORT_NO", p.documentId());
        row.put("PASSPORT_EXPIRY_DATE", p.in.document() == null || p.in.document().expirationDate() == null ? null
                : p.in.document().expirationDate().toString());
        row.put("IDENTITY_TYPE", p.identityType());
        row.put("NATIONALITY", p.in.nationality());
        row.put("ISSUSING_AUTHORITY", "");
        row.put("POLICY_NUMBER", "");
        String parent = parentKey(p, all);
        // One way kept the part before the first "-", round trip and multi-city the whole "first last-email".
        row.put("ASSOICATED_TO", trip == TripType.ONE_WAY ? (parent == null ? "" : parent.split("-")[0]) : parent);
        row.put("ADDRESS_1", "");
        row.put("ADDRESS_2", "");
        row.put("TRAVELER_ID", 0);
        row.put("CORPORATE_ID", 0);
        row.put("LAST_UPDATED_BY", in.agent().userId());
        row.put("LAST_MOD_TIME", now);
        row.put("ADDED_FROM_BACKOFFICE", null);
        row.put("PHONE_CODE", p.in.phoneCode());
        return row;
    }

    /** Legacy pax-segment amounts: the type's amounts divided by the number of passengers of the type. */
    private static Map<String, Object> paxSegment(Input in, Fare fare, Pax p, int segmentNo, Timestamp now) {
        PaxType type = p.paxType();
        int count = Math.max(1, in.flight().query().count(type));
        BigDecimal base = div(fare.base(type), count);
        BigDecimal tax = div(fare.tax(type), count);
        BigDecimal flightFare = div(fare.base(type).add(fare.tax(type)), count);
        FlightOffer.PaxCharges charges = fare.charges(type);
        BigDecimal markup = div(charges.markup(), count);
        BigDecimal discount = div(charges.discount(), count);
        BigDecimal serviceCharge = div(charges.serviceCharge(), count);
        BigDecimal paxFare = flightFare.add(serviceCharge).add(markup).subtract(discount);
        Map<String, Object> row = row();
        row.put("FB_BOOKING_REF_NO", in.bookingRef());
        row.put("SEGMENT_REF_NO", segmentNo);
        row.put("PASSENGER_NO", p.no);
        row.put("TICKET_NO", "");
        row.put("TICKET_BOOKING_STATUS", 0);
        row.put("FREQUENT_FLYER_NO", "");
        row.put("PREFERRED_MEAL", "");
        row.put("PREFERRED_SEAT", "");
        row.put("CREATION_TIME", now);
        row.put("LAST_MOD_TIME", now);
        row.put("PAX_BASE_FARE", base);
        row.put("PAX_FEE_N_TAXES", tax);
        row.put("PAX_FLIGHT_FARE", flightFare);
        row.put("PAX_ODEYSYS_MARKUP", markup);
        row.put("PAX_ODEYSYS_SERVICE_CHARGE", serviceCharge);
        row.put("PAX_ODEYSYS_DISCOUNT", discount);
        row.put("PAX_ODEYSYS_FARE", paxFare);
        row.put("UPDATED_PAX_BASE_FARE", base);
        row.put("UPDATED_PAX_FEE_N_TAXES", tax);
        row.put("UPDATED_PAX_FLIGHT_FARE", flightFare);
        row.put("UPDATED_PAX_ODEYSYS_FARE", paxFare);
        row.put("TT_PAX_BRANCH_ONFLY_MARKUP", null);
        row.put("TICKET_SUPPLIER_CARRIER_CODE", null);
        return row;
    }

    private static Map<String, Object> leg(String bookingRef, FlightOffer.Segment s, int segmentNo, int order,
                                           int legCount) {
        Map<String, Object> row = row();
        row.put("FB_BOOKING_REF_NO", bookingRef);
        row.put("SEGMENT_REF_NO", segmentNo);
        row.put("LEG_ORDER", order);
        row.put("ORIGIN", s.origin());
        row.put("DESTINATION", s.destination());
        row.put("DEPT_DATE", s.departure().toLocalDate().toString());
        row.put("ARR_DATE", s.arrival().toLocalDate().toString());
        row.put("DEPT_TIME", s.departure().toLocalTime().format(TIME));
        row.put("ARR_TIME", s.arrival().toLocalTime().format(TIME));
        row.put("AIRLINE_CODE", s.marketingCarrier());
        row.put("FLIGHT_NO", s.marketingFlightNumber());
        row.put("DEPT_TERMINAL", terminal(s.departureTerminal()));
        row.put("ARRIVAL_TERMINAL", terminal(s.arrivalTerminal()));
        Duration duration = Duration.ofMinutes(s.flightMinutes());
        row.put("FLIGHT_DURATION", duration.toHours() + "h " + (duration.toMinutes() % 60) + "m");
        row.put("NO_OF_STOPS", legCount);
        row.put("EQUIPMENT_TYPE", s.equipment());
        row.put("BOOKING_CLASS", str(rbd(s)));
        row.put("FARE_BASIS_CODE", null);
        // Legacy wrote operatedByAirlineName, which NDC legs never had: null when the carriers differ, else "".
        row.put("OPERATING_CARRIER", s.marketingCarrier() != null
                && !s.marketingCarrier().equalsIgnoreCase(s.operatingCarrier()) ? null : "");
        row.put("AIR_ARABIA_RPH", null);
        row.put("CABIN_CLASS", s.fare() == null || s.fare().cabinCode() == null ? "" : s.fare().cabinCode());
        return row;
    }

    /**
     * Legacy {@code TaxBreakupWrapper} entries: adult, child then infant lines of one passenger of the type, numbered
     * on; a round trip repeats them for segment 2 (both legacy journey options carried the whole offer).
     */
    static List<Map<String, Object>> taxBreakup(FlightOffer offer, String currency, int segments) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int seq = 1;
        for (int segment = 1; segment <= segments; segment++) {
            for (PaxType type : PaxType.values()) {
                FlightOffer.PaxFare paxFare = offer.paxFares().stream().filter(f -> f.type() == type).findFirst()
                        .orElse(null);
                if (paxFare == null) {
                    continue;
                }
                for (FlightOffer.TaxItem item : paxFare.taxBreakup()) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("sg", segment);
                    entry.put("ts", seq++);
                    entry.put("tt", 0);
                    entry.put("pt", type.ordinal());
                    entry.put("tc", item.code());
                    entry.put("am", item.amount() == null ? 0.0
                            : new BigDecimal(item.amount().toString()).setScale(2, RoundingMode.CEILING).doubleValue());
                    entry.put("ds", null);
                    entry.put("c", currency);
                    rows.add(entry);
                }
            }
        }
        return rows;
    }

    // ---------------------------------------------------------------- helpers

    /** The legacy {@code FlightFare} amounts of the offer, agency currency unless named actual (supplier currency). */
    private record Fare(BigDecimal total, BigDecimal base, BigDecimal tax, BigDecimal actualTotal,
                        BigDecimal actualBase, BigDecimal actualTax, String currency, String supplierCurrency,
                        BigDecimal rate, BigDecimal odeysys, BigDecimal markup, BigDecimal serviceCharge,
                        BigDecimal discount, BigDecimal agencyMarkup, BigDecimal agentMarkup, FlightOffer offer) {

        static Fare of(ConfirmedFlight flight) {
            FlightOffer offer = flight.offer();
            FlightOffer.Price price = offer.price();
            BigDecimal rate = price.rate() == null || price.rate().signum() == 0 ? BigDecimal.ONE : price.rate();
            FlightOffer.Pricing pricing = offer.pricing();
            String supplierCurrency = price.supplierCurrency() == null || price.supplierCurrency().isEmpty()
                    ? price.currency() : price.supplierCurrency();
            return new Fare(nz(price.total()), nz(price.base()), nz(price.taxes()),
                    nz(price.supplierTotal()), nz(price.base()).divide(rate, MC), nz(price.taxes()).divide(rate, MC),
                    price.currency(), supplierCurrency, rate,
                    pricing == null ? nz(price.total()) : nz(pricing.sellingPrice()),
                    pricing == null ? BigDecimal.ZERO : nz(pricing.markup()),
                    pricing == null ? BigDecimal.ZERO : nz(pricing.serviceCharge()),
                    pricing == null ? BigDecimal.ZERO : nz(pricing.discount()),
                    pricing == null ? BigDecimal.ZERO : nz(pricing.agencyMarkup()),
                    flight.agentMarkup() == null ? BigDecimal.ZERO : flight.agentMarkup(), offer);
        }

        BigDecimal base(PaxType type) {
            return offer.paxFares().stream().filter(f -> f.type() == type).map(f -> nz(f.base())).findFirst()
                    .orElse(BigDecimal.ZERO);
        }

        BigDecimal tax(PaxType type) {
            return offer.paxFares().stream().filter(f -> f.type() == type).map(f -> nz(f.taxes())).findFirst()
                    .orElse(BigDecimal.ZERO);
        }

        FlightOffer.PaxCharges charges(PaxType type) {
            FlightOffer.PaxCharges charges = offer.pricing() == null ? null : offer.pricing().of(type);
            return charges == null ? new FlightOffer.PaxCharges(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)
                    : new FlightOffer.PaxCharges(nz(charges.markup()), nz(charges.discount()),
                    nz(charges.serviceCharge()));
        }
    }

    /** A passenger with its legacy number (position, from 1) and e-mail after the entry-allowance rule. */
    private record Pax(int no, PassengerInput in, String email) {
        /** Legacy {@code calTitleEnum(TypeTitle name)}: the request code for 0..5, -1 otherwise. */
        Integer titleCode() {
            return in.title() != null && in.title() >= 0 && in.title() <= 5 ? in.title() : -1;
        }

        /** Legacy {@code calGender}: 1 female (Ms, Mrs, Miss), else 0. */
        int genderCode() {
            return in.title() != null && in.title() >= 1 && in.title() <= 3 ? 1 : 0;
        }

        /** Legacy {@code setPassengerTypeInToBean}: 0 adult (and unknown), 1 child, 2 infant. */
        int typeCode() {
            return in.passengerType() == null ? 0 : switch (in.passengerType()) {
                case 2 -> 1;
                case 3 -> 2;
                default -> 0;
            };
        }

        PaxType paxType() {
            return PaxType.values()[typeCode()];
        }

        String documentId() {
            return in.document() == null ? null : in.document().id();
        }

        /** Legacy {@code passportNumber}: set only for a passport document. */
        String passportNumber() {
            return in.document() != null && Objects.equals(in.document().type(), 1) ? in.document().id() : null;
        }

        /** {@code TravelDocType} ordinal: no document counted as a passport (1), as legacy. */
        Integer identityType() {
            if (in.document() == null) {
                return 1;
            }
            Integer type = in.document().type();
            return type != null && type >= 1 && type <= 3 ? type : type == null ? null : 0;
        }
    }

    private static List<Pax> paxOf(List<PassengerInput> inputs, String forcedEmail) {
        List<Pax> pax = new ArrayList<>();
        for (int i = 0; i < inputs.size(); i++) {
            PassengerInput p = inputs.get(i);
            pax.add(new Pax(i + 1, p, forcedEmail != null && !forcedEmail.isEmpty() ? forcedEmail : p.email()));
        }
        return pax;
    }

    /** Legacy {@code PassengerMapper.toList}: the infant's adult as "first last-email" (e-mail as entered). */
    private static String parentKey(Pax p, List<Pax> all) {
        if (p.in.assignedTo() == null) {
            return null;
        }
        return all.stream().filter(a -> Objects.equals(a.in.sequence(), p.in.assignedTo())).findFirst()
                .map(a -> a.in.firstName() + " " + a.in.lastName() + "-" + a.in.email()).orElse(null);
    }

    /** Legacy {@code CommonPortalUtil.calCabinType}. */
    static int cabinType(String cabin) {
        if (cabin == null) {
            return 0;
        }
        return switch (cabin.toUpperCase(Locale.ROOT)) {
            case "ECONOMY" -> 1;
            case "FIRSTCLASS", "FIRST", "FIRST CLASS" -> 4;
            case "PREMIUMECONOMY", "PREMIUM ECONOMY" -> 2;
            case "BUSINESS" -> 3;
            default -> 0;
        };
    }

    /** Legacy {@code totalJourneyDuration}: flight minutes plus the connection times, as text. */
    static long journeyMinutes(List<FlightOffer.Segment> segments) {
        long minutes = 0;
        for (int i = 0; i < segments.size(); i++) {
            minutes += segments.get(i).flightMinutes();
            if (i > 0) {
                minutes += Duration.between(segments.get(i - 1).arrival(), segments.get(i).departure()).toMinutes();
            }
        }
        return minutes;
    }

    private static FlightOffer.Baggage baggage(FlightOffer.JourneyFare fare, PaxType type) {
        return fare == null ? new FlightOffer.Baggage(type, null, null) : fare.baggageOf(type);
    }

    private static String rbd(FlightOffer.Segment s) {
        return s.fare() == null || s.fare().rbd() == null ? "" : s.fare().rbd();
    }

    private static String terminal(String terminal) {
        return terminal != null && !terminal.equalsIgnoreCase("Terminal") ? terminal : "";
    }

    private static BigDecimal div(BigDecimal value, int count) {
        return value.divide(BigDecimal.valueOf(count), MC);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String str(String value) {
        return value == null ? "" : value;
    }

    private static String first3(String value) {
        if (value == null) {
            return "";
        }
        String compact = value.replaceAll("\\s", "");
        return compact.length() > 3 ? compact.substring(0, 3) : compact;
    }

    static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> row() {
        return new LinkedHashMap<>();
    }
}

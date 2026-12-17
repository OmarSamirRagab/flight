package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.FlightInfo;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.FlightSegment;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.InvoiceInfo;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.JourneyInfo;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.Location;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.Passengers;
import com.odeysys.common.bookingdetails.dto.BookingConfirmationResponse.UserInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.ConfirmPassenger;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.AirportName;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.AllowanceRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.BookRow;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.InvoiceAmounts;
import com.odeysys.common.bookingdetails.repository.BookingConfirmationRepository.PaymentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.AgentOrderRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SsrRow;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * {@code GET /v2/viewETicket/{orderId}} and {@code GET /v2/bookingConfirm/{orderId}}: legacy
 * {@code BookingConfirmPortalServiceImpl.getTicketViewDto}. The two differ only for a booking whose prices are hidden
 * ({@code EMAIL_NOTIFICATION} 1): its e-ticket has no invoice, no extras' totals and no baggage price.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingConfirmationService {

    static final int BOOKED = 2;
    static final int ON_HOLD = 3;
    /** Not booked, booked, on hold, failed: the other statuses show no invoice. */
    private static final Set<Integer> WITH_INVOICE = Set.of(0, BOOKED, ON_HOLD, 4);
    private static final int PRICES_HIDDEN = 1;
    private static final int TICKET_TERMS = 1;
    private static final int MIN_DECIMALS = 2;
    static final String GALILEO = "Galileo";
    private static final Set<String> AIR_BLUE = Set.of("AirBlue", "AirBlueKSA");
    private static final Set<String> GDS = Set.of("Amadeus", GALILEO, "Sabre");
    private static final String GDS_HOLD = " Your Booking has been on hold for GDS PNR number: ";
    private static final String LCC_HOLD = " Your booking has been on hold for PNR number: ";
    private static final String LAST_TICKETING_DATE = " and last ticketing date is ";
    private static final String LAST_TICKETING_TIME = " and last ticketing time is ";
    private static final String TIME_LIMIT = " and TimeLimit is ";
    private static final DateTimeFormatter TICKETING_FORMAT =
            DateTimeFormatter.ofPattern("dd-MM-yyyy h:mm:ss a", Locale.ENGLISH);

    private final BookingDetailsRepository bookings;
    private final BookingConfirmationRepository repository;
    private final SystemSettingService settings;

    /**
     * The logged-in agent.
     *
     * @param agentId       group id of the agency (legacy session {@code agentId})
     * @param decimals      decimals of the agency's currency
     * @param roundUpStatus 0: totals go up to a whole unit
     */
    public record Viewer(String agencyCode, String agencyName, String agentId, String branchId, String countryId,
                         String email, String phone, int decimals, int roundUpStatus) {}

    public BookingConfirmationResponse load(String orderId, Viewer viewer, boolean eTicket) {
        List<FlightBookRow> books = bookings.flightBooks(orderId);
        if (books.isEmpty()) {
            throw new LegacyErrorModelException(409, String.format(BookingDetailsService.NOT_FOUND, orderId));
        }
        // Legacy took the first row without an order: the order's first booking.
        FlightBookRow book = books.getLast();
        if (book.agencyId() == null || !book.agencyId().equalsIgnoreCase(viewer.agencyCode())) {
            log.warn("[BookingConfirmationService][load] order={} refused: other agency", orderId);
            throw LegacyErrorModelException.unauthorized();
        }
        List<Integer> id = List.of(book.id());
        BookRow more = repository.book(book.id()).orElseThrow();
        List<SegmentRow> segments = bookings.segments(id);
        List<LegRow> legs = bookings.legs(id);
        List<SsrRow> ssrs = bookings.ssrs(id);
        AgentOrderRow order = bookings.agentOrder(orderId).orElse(null);
        PaymentRow payment = repository.newestPayment(orderId).orElse(null);
        double surcharge = payment == null ? 0 : payment.serviceCharge();

        boolean hidePrices = eTicket && more.emailNotification() == PRICES_HIDDEN;
        int decimals = Math.max(MIN_DECIMALS, viewer.decimals());
        PassengerInfo extras = BookingPassengerExtras.passengerInfo(book, segments, legs, bookings.passengers(id),
                bookings.paxSegments(id), ssrs, bookings.emds(id),
                ssrs.isEmpty() && viewer.roundUpStatus() == 0 ? 0 : decimals, hidePrices);
        String logo = lookup("logoPath", book, () -> repository.logoPath(book.agencyId()).orElse(null));

        return new BookingConfirmationResponse(order == null ? null : order.orderType(), surcharge,
                payment != null && isPaid(payment), holdMessage(book, more, segments),
                new UserInfo(bookings.organizationName(book.agencyId()).orElse(book.agencyId()), viewer.email(),
                        viewer.phone(), logo == null || logo.isEmpty() ? null : logo),
                bundles(ssrs, segments), extras.baggageMap(), terms(book, viewer),
                lookup("agentName", book, () -> agentName(order)), viewer.agentId(),
                viewer.agencyName() == null ? null : viewer.agencyName().replace("'", "*"),
                logo == null ? "" : logo,
                lookup("errorMsg", book, () -> repository.supplierError(book.bookingRefNo()).orElse("")), null,
                settings.isActionEnabled(BookingDetailsService.SHOW_BOOKING_UNDER_PROCESS),
                more.autoReissue() && Boolean.TRUE.equals(lookup("extrasBeforeReissue", book,
                        () -> repository.hadExtrasBeforeReissue(book.bookingRefNo()))),
                false, false, flightInfo(book, more, segments, order),
                hidePrices ? null : invoice(book, more, surcharge, decimals, viewer), journeys(book, segments, legs),
                hidePrices ? null : extras.passengerSSrSummary(), passengers(extras.passengerInfoList()));
    }

    /** Parts legacy left empty when their lookup failed. */
    private static <T> T lookup(String part, FlightBookRow book, Supplier<T> query) {
        try {
            return query.get();
        } catch (RuntimeException e) {
            log.error("[BookingConfirmationService][{}] booking={} not read", part, book.bookingRefNo(), e);
            return null;
        }
    }

    private String agentName(AgentOrderRow order) {
        if (order == null) {
            return "";
        }
        boolean agency = order.agencyId() != null && !order.agencyId().isEmpty()
                && !"null".equalsIgnoreCase(order.agencyId());
        return repository.contactName(agency ? order.agencyId() : order.branchId()).orElse("");
    }

    private String terms(FlightBookRow book, Viewer viewer) {
        Integer countryId = number(viewer.countryId());
        if (number(viewer.branchId()) == null || countryId == null || book.supplierName() == null) {
            return "";
        }
        String terms = lookup("terms", book,
                () -> repository.flightTerms(countryId, TICKET_TERMS, book.supplierName()).orElse(""));
        // As legacy, which wrote it into a script.
        return terms == null ? "" : terms.replace("'", "~");
    }

    private static FlightInfo flightInfo(FlightBookRow book, BookRow more, List<SegmentRow> segments,
                                         AgentOrderRow order) {
        Timestamp created = order == null ? null : order.creationTime();
        return new FlightInfo(
                created == null ? "" : created.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                book.bookingStatus(), more.hasError(), book.supplierName(), book.bookingRefNo(), book.tripType(),
                more.emailNotification(), more.totalFeeNTaxes(), book.origin(), book.destination(), book.orderId(),
                segments.isEmpty() ? "" : segments.getFirst().spPnr(),
                segments.isEmpty() ? "" : segments.getFirst().airlinePnr());
    }

    private InvoiceInfo invoice(FlightBookRow book, BookRow more, double surcharge, int decimals, Viewer viewer) {
        InvoiceAmounts amounts = repository.invoice(book.id()).orElse(null);
        if (amounts == null || !WITH_INVOICE.contains(book.bookingStatus())) {
            return null;
        }
        return ConfirmationAmounts.invoice(book, more, amounts, surcharge, decimals, viewer.decimals(),
                viewer.roundUpStatus());
    }

    /** Legacy {@code getPaymentStatus}: what counts as paid for each payment mode and gateway. */
    static boolean isPaid(PaymentRow p) {
        boolean paid = p.paymentAmount() > 0;
        boolean free = p.paymentAmount() == 0;
        int status = p.paymentStatus();
        if (p.paymentMode() == 2 && free && (status == 4 || status == 5)) {
            return true;
        }
        return switch (p.gatewayId()) {
            case 1, 3 -> paid && status == 5 || free && status == 4;
            case 2, 235 -> (paid || free) && (status == 5 || status == 12);
            case 14, 16 -> (paid || free) && status == 5;
            default -> false;
        };
    }

    /** Legacy {@code buildHoldBookingMessage}; the time limit is the one Galileo gave when the booking was held. */
    static String holdMessage(FlightBookRow book, BookRow more, List<SegmentRow> segments) {
        if (book.bookingStatus() != ON_HOLD || segments.isEmpty()) {
            return null;
        }
        String supplier = book.supplierName();
        SegmentRow first = segments.getFirst();
        boolean gdsPnr = first.spPnr() != null && !first.spPnr().isEmpty();
        if (gdsPnr && GALILEO.equals(supplier)) {
            String limit = timeLimit(book.holdTimeLimit());
            return GDS_HOLD + first.spPnr() + (limit == null ? "" : TIME_LIMIT + limit);
        }
        if (gdsPnr && (supplier == null || !AIR_BLUE.contains(supplier))) {
            return GDS_HOLD + first.spPnr() + LAST_TICKETING_DATE + format(more.lastTicketingDate())
                    + (more.lastTicketingZone() == null ? ""
                    : LAST_TICKETING_TIME + format(more.lastTicketingZone()));
        }
        if (first.airlinePnr() != null && !first.airlinePnr().isEmpty()
                && (supplier == null || !GDS.contains(supplier))) {
            return LCC_HOLD + first.airlinePnr() + LAST_TICKETING_DATE + format(more.lastTicketingDate());
        }
        return null;
    }

    /** The text after the first "BY" of the airline's remark, e.g. "21NOV 1351 CAI TIME ZONE ...". */
    static String timeLimit(String remark) {
        if (remark == null || remark.isEmpty()) {
            return null;
        }
        int by = remark.indexOf("BY");
        return by < 0 ? remark : remark.substring(by + 2).trim();
    }

    private static String format(Timestamp time) {
        return time == null ? null : time.toLocalDateTime().format(TICKETING_FORMAT);
    }

    private static Map<String, Set<String>> bundles(List<SsrRow> ssrs, List<SegmentRow> segments) {
        Map<Integer, String> routes = new HashMap<>();
        segments.forEach(s -> routes.put(s.segmentNo(), s.origin() + "-" + s.destination()));
        Map<String, Set<String>> result = new LinkedHashMap<>();
        ssrs.stream().filter(s -> s.ssrType() == BookingPassengerExtras.BUNDLE && routes.containsKey(s.segmentRefNo()))
                .forEach(s -> result.computeIfAbsent(routes.get(s.segmentRefNo()), k -> new LinkedHashSet<>())
                        .add(s.description()));
        return result;
    }

    private static Passengers passengers(List<ConfirmPassenger> list) {
        return new Passengers(count(list, 0), count(list, 1), count(list, 2), list);
    }

    private static int count(List<ConfirmPassenger> list, int type) {
        return list == null ? 0 : (int) list.stream().filter(p -> p.passengerType() == type).count();
    }

    // ---------------------------------------------------------------- journeys

    private List<JourneyInfo> journeys(FlightBookRow book, List<SegmentRow> segments, List<LegRow> legs) {
        Set<String> airportCodes = new HashSet<>();
        segments.forEach(s -> {
            airportCodes.add(s.origin());
            airportCodes.add(s.destination());
        });
        legs.forEach(l -> {
            airportCodes.add(l.origin());
            airportCodes.add(l.destination());
        });
        airportCodes.removeIf(Objects::isNull);
        Set<String> airlineCodes = new HashSet<>();
        legs.forEach(l -> airlineCodes.add(l.airlineCode()));
        airlineCodes.removeIf(Objects::isNull);
        Map<String, AirportName> airports = repository.airportNames(airportCodes);
        Map<String, String> airlines = repository.airlineNames(airlineCodes);
        Map<String, String> equipment = new HashMap<>();
        repository.equipment(book.id())
                .forEach(e -> equipment.put(e.segmentRefNo() + "-" + e.legOrder(), e.equipment()));
        Map<Integer, AllowanceRow> allowances = new HashMap<>();
        repository.allowances(book.id()).forEach(a -> allowances.put(a.segmentNo(), a));
        Map<Integer, Integer> cabins = new HashMap<>();
        segments.forEach(s -> cabins.put(s.segmentNo(), s.cabinClass()));

        Map<Integer, List<FlightSegment>> flights = new HashMap<>();
        String arrival = null;
        for (LegRow leg : legs) {
            String waiting = arrival == null ? "" : waitingTime(arrival, leg.deptDate() + " " + leg.deptTime());
            arrival = leg.arrDate() + " " + leg.arrTime();
            flights.computeIfAbsent(leg.segmentRefNo(), k -> new ArrayList<>()).add(new FlightSegment(
                    leg.flightDuration(), leg.airlineCode(), airlines.get(leg.airlineCode()),
                    leg.cabinClass() == null || leg.cabinClass().isEmpty()
                            ? cabin(cabins.getOrDefault(leg.segmentRefNo(), 0)) : leg.cabinClass(),
                    leg.flightNo(), leg.operatingCarrier(), location(leg.origin(), airports),
                    location(leg.destination(), airports), dateTime(leg.arrDate(), leg.arrTime()),
                    dateTime(leg.deptDate(), leg.deptTime()), leg.deptDate(), leg.deptTerminal(), leg.arrTerminal(),
                    leg.segmentRefNo(), waiting, equipment.get(leg.segmentRefNo() + "-" + leg.legOrder())));
        }
        return segments.stream().map(s -> {
            List<FlightSegment> own = flights.getOrDefault(s.segmentNo(), List.of());
            AllowanceRow bag = allowances.getOrDefault(s.segmentNo(),
                    new AllowanceRow(s.segmentNo(), null, null, null, null, null));
            return new JourneyInfo(city(s.origin(), airports), city(s.destination(), airports), s.origin(),
                    s.destination(), s.inclCheckInBaggage(), bag.adultCabin(), bag.childCheckIn(), bag.childCabin(),
                    bag.infantCheckIn(), bag.infantCabin(), own.isEmpty() ? "" : own.getFirst().deptDate(),
                    s.vendorType(), s.segmentNo(), own.isEmpty() ? "" : own.getLast().deptDate(), own);
        }).toList();
    }

    private static String city(String code, Map<String, AirportName> airports) {
        AirportName airport = airports.get(code);
        return airport == null ? "" : airport.city();
    }

    private static Location location(String code, Map<String, AirportName> airports) {
        AirportName airport = airports.get(code);
        return new Location(airport == null ? "" : airport.airport(), code, airport == null ? "" : airport.city());
    }

    private static String cabin(int cabinClass) {
        return switch (cabinClass) {
            case 1 -> "ECONOMY";
            case 2 -> "PREMIUM ECONOMY";
            case 3 -> "BUSINESS";
            case 4 -> "FIRST CLASS";
            default -> "0";
        };
    }

    private static String dateTime(String date, String time) {
        try {
            return LocalDateTime.of(LocalDate.parse(date), LocalTime.parse(time)).toString();
        } catch (DateTimeException | NullPointerException e) {
            return "";
        }
    }

    /** Legacy {@code differenceBetweenDate}: "2 h 30 m"; "" unless both times have seconds. */
    static String waitingTime(String arrival, String departure) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        try {
            long minutes = (format.parse(departure).getTime() - format.parse(arrival).getTime()) / 60_000;
            return minutes / 60 + " h " + minutes % 60 + " m";
        } catch (ParseException e) {
            return "";
        }
    }

    private static Integer number(String value) {
        try {
            return value == null ? null : Integer.valueOf(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}

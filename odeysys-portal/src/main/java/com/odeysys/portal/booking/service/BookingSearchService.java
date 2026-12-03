package com.odeysys.portal.booking.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.BookingRow;
import com.odeysys.portal.booking.dto.SearchRequest;
import com.odeysys.portal.booking.dto.StatusOption;
import com.odeysys.portal.booking.repository.BookingSearchRepository;
import com.odeysys.portal.booking.repository.BookingSearchRepository.FlightBookRow;
import com.odeysys.portal.booking.repository.BookingSearchRepository.OrderRow;
import com.odeysys.portal.booking.repository.BookingSearchRepository.SegmentRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * My bookings: the agency's flight orders. Port of legacy {@code SearchBookingAppServiceImpl},
 * {@code MyBookingService} / {@code MyBookingDaoImpl} (same joins, filters, grouping and pay-and-book rules). Every
 * filter is a bound parameter: legacy concatenated them, and a crafted e-mail or reference could escape the agency
 * filter.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingSearchService {

    static final String DATE_REQUIRED = "Date cannot be null or empty";
    static final String RANGE_TOO_LONG = "Please Choose Valid Date Between 6 Months";
    private static final int ON_HOLD = 3;
    private static final int LCC = 0;
    private static final int GDS = 1;
    private static final Set<String> GDS_SUPPLIERS = Set.of("amadeus", "galileo", "sabre", "tbo lcc");

    private final BookingSearchRepository repository;

    /** Suppliers whose held bookings can be paid until the last ticketing date (legacy SupplierSettingsSingleton). */
    @Value("${odeysys.portal.time-limit-hold-suppliers:NDCWT}")
    private List<String> timeLimitHoldSuppliers;

    public List<StatusOption> statuses(String typeName) {
        return repository.findStatuses(typeName);
    }

    // ---------------------------------------------------------------- search

    public PaginatedResponse<BookingRow> search(PortalSessionUser user, SearchRequest request, int page, int size) {
        if (isBlank(request.startDate()) || isBlank(request.endDate())) {
            throw LegacyApiException.badRequest(DATE_REQUIRED);
        }
        LocalDate from;
        LocalDate to;
        try {
            from = LocalDate.parse(request.startDate().trim());
            to = LocalDate.parse(request.endDate().trim());
        } catch (DateTimeParseException e) {
            throw LegacyApiException.badRequest(DATE_REQUIRED);
        }
        if (ChronoUnit.DAYS.between(from, to) > 183) {
            throw LegacyApiException.badRequest(RANGE_TOO_LONG);
        }

        Long total = repository.countBookings(user.getAgencyCode(), request, from, to);
        List<OrderRow> raws = repository.findOrders(user.getAgencyCode(), request, from, to, page, size);
        if (raws.isEmpty()) {
            // Legacy answered "nothing found" with a null payload.
            return new PaginatedResponse<>(null, total == null ? 0 : total);
        }
        List<BookingRow> rows = raws.stream().map(raw -> new BookingRow(raw.flightId(), raw.orderId(), raw.client(),
                raw.ref(), raw.bookedBy(), raw.orderDate(), raw.total(), raw.orderStatus(), raw.bookingStatus(),
                raw.vendorType(), raw.lastTicketing(),
                raw.bookingStatus() == ON_HOLD && payAndBookAllowed(user, raw.orderId()),
                payAndBookDisabled(raw.ref(), raw.bookingStatus(), raw.vendorType(), raw.lastTicketing(), raw.supplier())))
                .toList();
        return new PaginatedResponse<>(rows, total == null ? 0 : total);
    }

    // ---------------------------------------------------------------- pay and book

    /** Legacy {@code isPayAndBookDisabled}: only a held booking, still payable and not being transferred. */
    private boolean payAndBookDisabled(String bookingRef, int bookingStatus, int vendorType, String lastTicketing,
                                       String supplier) {
        Integer pendingTransfers = repository.countPendingTransfers(bookingRef);
        if (pendingTransfers != null && pendingTransfers > 0) {
            return true;
        }
        if (bookingStatus != ON_HOLD) {
            return true;
        }
        if (vendorType == GDS || timeLimitHoldSuppliers.contains(supplier)) {
            return lastTicketing == null || LocalDateTime.parse(lastTicketing).isBefore(LocalDateTime.now());
        }
        return vendorType != LCC;
    }

    /**
     * Legacy {@code validatePayAndBook}: false when an airline "book" rule blocks the route (domestic or
     * international) for the agency, its branch or the supplier.
     */
    private boolean payAndBookAllowed(PortalSessionUser user, String orderId) {
        try {
            FlightBookRow booking = repository.findFirstFlightBook(orderId, user.getAgencyCode()).orElse(null);
            if (booking == null) {
                return false;
            }
            List<SegmentRow> segments = repository.findSegments(booking.id());
            String carrier = segments.isEmpty() ? null : segments.get(0).carrier();
            String airlineType = booking.supplier() != null
                    && GDS_SUPPLIERS.contains(booking.supplier().toLowerCase()) ? "1" : "0";
            List<int[]> rules;
            if (booking.branchId() != null) {
                rules = repository.findBranchBookRules(carrier, booking.branchId(), airlineType);
            } else {
                Integer supplierId = repository.findSupplierId(booking.supplier()).orElse(null);
                if (supplierId == null) {
                    return false;
                }
                rules = repository.findAgencyBookRules(user.getAgentId(), carrier, airlineType, supplierId);
            }
            if (rules.isEmpty()) {
                return true;
            }
            int domestic = rules.get(0)[0];
            int international = rules.get(0)[1];
            List<String[]> legs = Objects.equals(booking.tripType(), 2)
                    ? segments.stream().map(s -> new String[]{s.origin(), s.destination()}).toList()
                    : List.<String[]>of(new String[]{booking.origin(), booking.destination()});
            for (String[] leg : legs) {
                String originCountry = countryOfAirport(leg[0]);
                String destinationCountry = countryOfAirport(leg[1]);
                boolean sameCountry = originCountry != null && originCountry.equals(destinationCountry);
                if ((sameCountry && domestic == 1) || (!sameCountry && international == 1)) {
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            log.error("[BookingSearchService][payAndBookAllowed] order {}", orderId, e);
            return false;
        }
    }

    private String countryOfAirport(String airportCode) {
        return repository.findCountryOfAirport(airportCode);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Comma list helper kept for configuration binding of {@link #timeLimitHoldSuppliers}. */
    static List<String> splitList(String value) {
        return value == null ? List.of() : Arrays.stream(value.split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).collect(Collectors.toList());
    }
}

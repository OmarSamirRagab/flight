package com.odeysys.common.bookingdetails.service;

import com.ibm.icu.util.TimeZone;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository.ConfigAirlineRow;
import com.odeysys.common.bookingdetails.repository.BookingActionsRepository.VoidConfigRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.FlightBookRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.LegRow;
import com.odeysys.common.bookingdetails.repository.BookingDetailsRepository.SegmentRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Whether a booking can still be voided: legacy {@code VoidEligibilityServiceImpl}. An admin void configuration must
 * cover the agency and the ticketing credential and accept the booking, before the earlier of the end of the booking
 * day (in the credential's country) and the configured hours before departure. Any failure means no void.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VoidEligibilityService {

    /** Booked, partially cancelled, partially voided. */
    static final Set<Integer> ACTIVE_STATUSES = Set.of(2, 9, 30);
    private static final int GDS = 1;
    /** The one connector outside the NDC integration service that voids by itself. */
    private static final String ETHIOPIA = "Ethiopia";
    private static final int DATE_LENGTH = 10;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H[:m[:s]]");

    private final BookingActionsRepository repository;

    public boolean isAllowed(BookingRows booking) {
        return isAllowed(booking, Instant.now());
    }

    boolean isAllowed(BookingRows booking, Instant now) {
        try {
            return check(booking, now);
        } catch (RuntimeException e) {
            log.error("[VoidEligibilityService][isAllowed] booking={} check failed, void not offered",
                    booking.book().bookingRefNo(), e);
            return false;
        }
    }

    private boolean check(BookingRows booking, Instant now) {
        FlightBookRow book = booking.book();
        int credentialId = booking.credentialId();
        if (!ACTIVE_STATUSES.contains(book.bookingStatus()) || booking.segments().isEmpty()
                || !isSupplierVoidSupported(booking) || credentialId == 0 || isNoOrganization(book.agencyId())
                || book.creationTime() == null) {
            return false;
        }
        int agencyGroupId = repository.agencyGroupId(book.agencyId()).orElse(0);
        if (agencyGroupId <= 0) {
            return false;
        }
        List<VoidConfigRow> configs = repository.voidConfigs(agencyGroupId, credentialId);
        if (configs.isEmpty()) {
            return false;
        }
        Optional<Instant> departure = departure(booking.legs());
        Optional<ZoneId> zone = repository.credentialCountryCode(credentialId).flatMap(code -> zoneOf(code, now));
        if (departure.isEmpty() || zone.isEmpty() || !now.isBefore(departure.get())) {
            return false;
        }
        ZonedDateTime endOfBookingDay = Instant.ofEpochMilli(book.creationTime().getTime()).atZone(zone.get())
                .toLocalDate().plusDays(1).atStartOfDay(zone.get());
        Map<Integer, List<String>> airlines = airlines(configs);
        return configs.stream().anyMatch(config -> accepts(config, airlines.getOrDefault(config.id(), List.of()),
                booking) && now.isBefore(endOfBookingDay.toInstant())
                && now.isBefore(departure.get().minusSeconds(
                        3600L * (config.voidHours() == null ? 0 : config.voidHours()))));
    }

    static boolean isSupplierVoidSupported(BookingRows booking) {
        String supplier = booking.book().supplierName();
        return !booking.segments().isEmpty() && booking.segments().getFirst().vendorType() == GDS
                || SupplierAfterSales.ticketVoid(supplier) || ETHIOPIA.equalsIgnoreCase(supplier);
    }

    static boolean isNoOrganization(String organizationId) {
        return organizationId == null || organizationId.isBlank() || "null".equalsIgnoreCase(organizationId);
    }

    private Map<Integer, List<String>> airlines(List<VoidConfigRow> configs) {
        List<Integer> ids = configs.stream().filter(VoidEligibilityService::namesAirlines).map(VoidConfigRow::id)
                .toList();
        return ids.isEmpty() ? Map.of() : repository.voidConfigAirlines(ids).stream()
                .collect(Collectors.groupingBy(ConfigAirlineRow::configId,
                        Collectors.mapping(row -> carrier(row.airlineCode()), Collectors.toList())));
    }

    private static boolean namesAirlines(VoidConfigRow config) {
        return Objects.equals(config.supplierType(), GDS) && !config.allAirlines();
    }

    private static boolean accepts(VoidConfigRow config, List<String> airlines, BookingRows booking) {
        if (!Objects.equals(booking.segments().getFirst().vendorType(), config.supplierType())) {
            return false;
        }
        if (namesAirlines(config)) {
            List<String> carriers = booking.segments().stream().map(s -> carrier(s.marketingCarrier())).toList();
            boolean anyAccepted = carriers.stream().anyMatch(c -> config.restrictedAirline() ? !airlines.contains(c)
                    : airlines.isEmpty() || airlines.contains(c));
            if (carriers.contains("") || !anyAccepted) {
                return false;
            }
        }
        return config.codeShareEligible() || !isCodeShare(booking);
    }

    /** A flight operated by another carrier than the one selling it, or flights sold by more than one carrier. */
    private static boolean isCodeShare(BookingRows booking) {
        return booking.legs().stream().anyMatch(l -> operatedByAnother(l.airlineCode(), l.operatingCarrier()))
                || booking.segments().stream()
                        .anyMatch(s -> operatedByAnother(s.marketingCarrier(), s.operatingCarrier()))
                || distinct(booking.legs().stream().map(LegRow::airlineCode)) > 1
                || distinct(booking.segments().stream().map(SegmentRow::marketingCarrier)) > 1;
    }

    private static boolean operatedByAnother(String marketing, String operating) {
        String seller = carrier(marketing);
        String operator = carrier(operating);
        return !seller.isEmpty() && !operator.isEmpty() && !seller.equals(operator);
    }

    private static long distinct(Stream<String> carriers) {
        return carriers.map(VoidEligibilityService::carrier).filter(c -> !c.isEmpty()).distinct().count();
    }

    private static String carrier(String code) {
        return code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
    }

    /** Departure of the first flight with a date; its time is local to the airport (a fixed GMT offset). */
    private Optional<Instant> departure(List<LegRow> legs) {
        Optional<LegRow> first = legs.stream()
                .filter(leg -> leg.deptDate() != null && leg.deptDate().length() >= DATE_LENGTH)
                .min(Comparator.comparingInt(LegRow::segmentRefNo).thenComparingInt(LegRow::legOrder));
        if (first.isEmpty() || first.get().deptTime() == null || first.get().deptTime().isBlank()) {
            return Optional.empty();
        }
        LocalDateTime local;
        try {
            local = LocalDateTime.of(LocalDate.parse(first.get().deptDate().substring(0, DATE_LENGTH)),
                    LocalTime.parse(first.get().deptTime().trim(), TIME));
        } catch (DateTimeException e) {
            return Optional.empty();
        }
        return repository.airportGmt(first.get().origin())
                .map(gmt -> local.toInstant(ZoneOffset.ofTotalSeconds((int) Math.round(gmt * 3600))));
    }

    /** The country's zone whose day ends first, from the ICU country data (the JDK has no such mapping). */
    static Optional<ZoneId> zoneOf(String countryCode, Instant at) {
        if (countryCode.isBlank()) {
            return Optional.empty();
        }
        return TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION,
                        countryCode.trim().toUpperCase(Locale.ROOT), null).stream()
                .filter(ZoneId.getAvailableZoneIds()::contains).map(ZoneId::of)
                .max(Comparator.comparingInt(zone -> zone.getRules().getOffset(at).getTotalSeconds()));
    }
}

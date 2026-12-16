package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.service.FlightSearchPortalService;
import com.odeysys.portal.quotation.dto.QuotePassenger;
import com.odeysys.portal.quotation.dto.QuotePassenger.Ancillaries;
import com.odeysys.portal.quotation.dto.QuotePassenger.Baggage;
import com.odeysys.portal.quotation.dto.QuotePassenger.BaggageDirection;
import com.odeysys.portal.quotation.dto.QuotePassenger.BaggageOption;
import com.odeysys.portal.quotation.dto.QuotePassenger.BundleDirection;
import com.odeysys.portal.quotation.dto.QuotePassenger.BundleMetaData;
import com.odeysys.portal.quotation.dto.QuotePassenger.BundleOption;
import com.odeysys.portal.quotation.dto.QuotePassenger.Bundles;
import com.odeysys.portal.quotation.dto.QuotePassenger.Meal;
import com.odeysys.portal.quotation.dto.QuotePassenger.MealOption;
import com.odeysys.portal.quotation.dto.QuotePassenger.RouteAncillary;
import com.odeysys.portal.quotation.dto.QuotePassenger.Row;
import com.odeysys.portal.quotation.dto.QuotePassenger.Seat;
import com.odeysys.portal.quotation.dto.QuotePassenger.SeatInfo;
import com.odeysys.portal.quotation.dto.QuotePassenger.ServiceQuote;
import com.odeysys.portal.quotation.dto.QuotePassenger.ServiceQuoteData;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import com.odeysys.portal.quotation.repository.QuotationRepository.PaxDocuments;
import com.odeysys.portal.quotation.repository.QuotationRepository.QuotePassengerRow;
import com.odeysys.portal.quotation.repository.QuotationRepository.QuoteSsrRow;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /v2/quotation/{quotationId}} (header {@code FlightToken}): the passengers and extras of a quote saved from
 * the passenger page, to fill that page again. Port of legacy {@code QuotationServiceV2Impl.getPassengersWithSSR}.
 */
@Slf4j
@Service
public class QuotationPassengerService {

    static final String MSG_INVALID_PARAMS = "One or more parameters are invalid or missing.";

    /** Legacy {@code DateUtil.formatStrings}: the first pattern of the text's length that parses wins. */
    private static final List<String> DATE_PATTERNS = List.of("yyyy-MM-dd'T'HH:mm:ss", "dd-MM-yy", "dd-MM-yyyy",
            "MM-dd-yyyy", "yyyy-MM-dd", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm:ss.SSS", "yyyy-MM-dd HH:mm:ss.SSSZ",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "dd/MM/yy", "dd/MM/yyyy", "MM/dd/yyyy", "yyyy/MM/dd",
            "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm:ss.SSS", "yyyy/MM/dd HH:mm:ss.SSSZ");

    private static final String[] TITLES = {"Mr", "Ms", "Mrs", "Miss", "Mstr", "Infant"};

    private final QuotationRepository repository;
    private final ConfirmedFlightLoader flightLoader;
    private final boolean enabled;

    public QuotationPassengerService(QuotationRepository repository, ConfirmedFlightLoader flightLoader,
                                     @Value("${odeysys.flight.search.enabled:false}") boolean enabled) {
        this.repository = repository;
        this.flightLoader = flightLoader;
        this.enabled = enabled;
    }

    public List<QuotePassenger> passengers(PortalSessionUser user, String flightToken, String quotationId) {
        if (!enabled) {
            throw new LegacyErrorModelException(503, FlightSearchPortalService.MSG_DISABLED);
        }
        if (flightToken == null || flightToken.isBlank()) {
            throw new LegacyErrorModelException(400, MSG_INVALID_PARAMS);
        }
        // Legacy only read the trip type from the token; the flight must still exist and be the caller's.
        flightLoader.load(flightToken.trim(), user.getAgencyCode(), user.getUserId());
        if (!repository.quoteBelongsTo(quotationId, user.getAgentId())) {
            throw LegacyErrorModelException.unauthorized();
        }

        List<QuotePassengerRow> rows = repository.findQuotePassengers(quotationId);
        Map<Integer, List<QuoteSsrRow>> ssrsBySeq = new HashMap<>();
        for (QuoteSsrRow ssr : repository.findQuoteSsrs(quotationId)) {
            ssrsBySeq.computeIfAbsent(ssr.passengerSeq(), k -> new ArrayList<>()).add(ssr);
        }
        // Legacy kept this map in a static field shared by all requests; here it is per quote.
        Map<String, Integer> seqByName = new HashMap<>();
        for (QuotePassengerRow row : rows) {
            seqByName.put(row.firstName() + " " + row.lastName(), row.passengerSeq());
        }
        List<QuotePassenger> result = new ArrayList<>();
        for (QuotePassengerRow row : rows) {
            result.add(passenger(row, seqByName, ssrsBySeq.getOrDefault(row.passengerSeq(), List.of()),
                    user.getAgencyCurrency()));
        }
        return result;
    }

    private QuotePassenger passenger(QuotePassengerRow row, Map<String, Integer> seqByName, List<QuoteSsrRow> ssrs,
                                     String currency) {
        Date dob = parseDate(row.dob());
        int age = age(dob);
        Integer assignedTo = null;
        if (row.assignedTo() != null) {
            assignedTo = seqByName.get(row.assignedTo().split("-", 2)[0].trim());
        }
        return new QuotePassenger(row.passengerSeq(), age < 2 ? 3 : age > 12 ? 1 : 2, titleCode(row.title()),
                assignedTo, new QuotePassenger.Name(row.firstName(), row.lastName()), row.passengerSeq() == 1, dob,
                row.emailId(), phone(row.mobileNo()), document(row), row.nationality(),
                row.travellerId() == null ? null : row.travellerId().toString(), null, null, null,
                new ServiceQuote(serviceQuote(ssrs), currency));
    }

    private QuotePassenger.Document document(QuotePassengerRow row) {
        if (row.passportNo() == null) {
            return new QuotePassenger.Document(1, null, null);
        }
        Date expiry = row.passportExpiry() == null ? null : parseDate(row.passportExpiry());
        // Legacy failed with a 500 when the traveller did not exist; a passport is assumed then.
        PaxDocuments pax = row.travellerId() == null ? null
                : repository.findPaxDocuments(row.travellerId()).orElse(null);
        int type = 1;
        if (pax != null && row.passportNo().equalsIgnoreCase(pax.iqamaNumber())) {
            type = 2;
        } else if (pax != null && row.passportNo().equalsIgnoreCase(pax.nationalIdNumber())) {
            type = 3;
        }
        return new QuotePassenger.Document(type, row.passportNo(), expiry);
    }

    /** Legacy: {@code code-number} or a bare number; a number that is not one gives 0 (legacy failed with a 500). */
    static QuotePassenger.Phone phone(String mobileNo) {
        if (mobileNo == null) {
            return null;
        }
        String[] parts = mobileNo.split("-");
        if (parts.length == 2) {
            return new QuotePassenger.Phone(number(parts[1]), parts[0]);
        }
        if (parts.length == 1) {
            return new QuotePassenger.Phone(number(parts[0]), null);
        }
        return new QuotePassenger.Phone(0, null);
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static Integer titleCode(String title) {
        for (int i = 0; i < TITLES.length; i++) {
            if (TITLES[i].equalsIgnoreCase(title)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Legacy {@code buildFlightServiceQuote}. Every extra goes to the onward lists: legacy compared the token's trip
     * type label ({@code RoundTrip}) with {@code "ROUND_TRIP"}, so the return lists stay empty, kept as is.
     */
    static ServiceQuoteData serviceQuote(List<QuoteSsrRow> ssrs) {
        Map<String, Route> routes = new LinkedHashMap<>();
        List<BaggageOption> baggage = new ArrayList<>();
        Map<String, List<BundleOption>> bundles = new LinkedHashMap<>();
        Map<String, String[]> bundleRoutes = new HashMap<>();
        for (QuoteSsrRow ssr : ssrs) {
            if (ssr.ssrType() == null) {
                continue;
            }
            double amount = ssr.ssrAmount() == null ? 0 : ssr.ssrAmount();
            switch (ssr.ssrType()) {
                case 0 -> baggage.add(new BaggageOption(ssr.description(), amount, null));
                case 1 -> routes.computeIfAbsent(ssr.origin() + "/" + ssr.destination(), k -> new Route()).meals
                        .add(new MealOption(null, ssr.description(), amount, ssr.ssrCode(), null, null));
                case 2 -> routes.computeIfAbsent(ssr.origin() + "/" + ssr.destination(), k -> new Route()).seats
                        .add(new Row(0, List.of(new SeatInfo(ssr.description(), ssr.ssrCode(), amount, null))));
                case 3 -> {
                    String key = ssr.origin() + "\u0000" + ssr.destination();
                    bundleRoutes.putIfAbsent(key, new String[]{ssr.origin(), ssr.destination()});
                    // Legacy built the included services list but never set it on the metadata.
                    bundles.computeIfAbsent(key, k -> new ArrayList<>()).add(new BundleOption(ssr.ssrCode(), 0, 0, 0,
                            null, new BundleMetaData(0, 0, 0, 0, 0, 0, 0, 0, 0, ssr.ssrCode(), ssr.description(),
                                    ssr.origin(), ssr.destination(), null, null, 0, null)));
                }
                default -> {
                }
            }
        }
        List<RouteAncillary> onwardRoutes = new ArrayList<>();
        routes.forEach((route, r) -> onwardRoutes.add(new RouteAncillary(route,
                r.seats.isEmpty() ? null : new Seat(0, 0, r.seats), r.meals.isEmpty() ? null : new Meal(r.meals))));
        List<BundleDirection> onwardBundles = new ArrayList<>();
        bundles.forEach((key, options) -> {
            String[] od = bundleRoutes.get(key);
            onwardBundles.add(new BundleDirection(od[0], od[1], options));
        });
        return new ServiceQuoteData(new Ancillaries(onwardRoutes, new ArrayList<>()),
                new Baggage(new BaggageDirection(baggage), new BaggageDirection(new ArrayList<>())),
                new Bundles(onwardBundles, new ArrayList<>()), null, null);
    }

    private static final class Route {
        final List<Row> seats = new ArrayList<>();
        final List<MealOption> meals = new ArrayList<>();
    }

    /** Legacy {@code DateUtil.parseDateFromStr} for the stored formats; null when none parses. */
    static Date parseDate(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String value = text.trim();
        for (String pattern : DATE_PATTERNS) {
            if (pattern.length() == value.length()) {
                SimpleDateFormat format = new SimpleDateFormat(pattern);
                format.setLenient(false);
                try {
                    return format.parse(value);
                } catch (ParseException ignored) {
                    // next pattern of the same length
                }
            }
        }
        try {
            return Date.from(LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int age(Date dob) {
        if (dob == null) {
            return 0;
        }
        LocalDate birth = dob.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        return Period.between(birth, LocalDate.now()).getYears();
    }
}

package com.odeysys.portal.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.FlightSearchService;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.web.CorrelationIdFilter;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.dto.PreferredAirline;
import com.odeysys.portal.flight.dto.Route;
import com.odeysys.portal.flight.dto.SearchRequest;
import com.odeysys.portal.flight.dto.SearchResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Flight search for an agent: port of legacy {@code SearchAppPortalService.getSearchResult} and the request side of
 * {@code SearchAppPortalServiceImpl}. Suppliers are searched through {@link FlightSearchService}.
 */
@Slf4j
@Service
public class FlightSearchPortalService {

    public static final String MSG_SESSION_EXPIRED = "Your session has expired. Please log in again.";
    static final String MSG_INVALID_DATE = "Please Choose Valid Date";
    static final String MSG_NO_RESULTS = "No Results";
    static final String MSG_TOO_MANY = "Can't proceed with your request at the moment, Please Try again";
    public static final String MSG_DISABLED = "Flight search is not available on this server yet";
    private static final DateTimeFormatter ROUTE_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private final FlightSearchService searchService;
    private final SearchResponseMapper responseMapper;
    private final boolean enabled;

    public FlightSearchPortalService(FlightSearchService searchService, SearchResponseMapper responseMapper,
                                     @Value("${odeysys.flight.search.enabled:false}") boolean enabled) {
        this.searchService = searchService;
        this.responseMapper = responseMapper;
        this.enabled = enabled;
    }

    public SearchResponse search(PortalSessionUser user, SearchRequest request) {
        if (!enabled) {
            // Off until the remaining search filters (blackout flights, flight tags, supplier filtration) are ported.
            throw new LegacyErrorModelException(503, MSG_DISABLED);
        }
        boolean sellsFlights = user.getProducts() != null && user.getProducts().stream()
                .anyMatch(product -> product.productId() == SupplierAccountRepository.FLIGHT_PRODUCT_ID);
        if (!sellsFlights) {
            throw new LegacyErrorModelException(401, MSG_SESSION_EXPIRED);
        }
        FlightSearchQuery query = toQuery(request);

        FlightSearchService.Outcome outcome;
        try {
            outcome = searchService.search(searcher(user), query);
        } catch (FlightSearchService.TooManySearchesException e) {
            throw new LegacyErrorModelException(429, MSG_TOO_MANY);
        }
        if (!outcome.hasAccounts()) {
            throw new LegacyErrorModelException(409, MSG_NO_RESULTS);
        }
        log.info("[FlightSearchPortalService][search] agency={} offers={} supplierErrors={}", user.getAgencyCode(),
                outcome.offers().size(), outcome.errors().size());
        return responseMapper.map(outcome.offers(), query.tripType(), user.getRoundUpStatus(),
                user.getActualDecimalCount(), outcome.sponsoredOfferId());
    }

    /** The searching agent as the flight services need it. */
    public static FlightSearchService.Searcher searcher(PortalSessionUser user) {
        return new FlightSearchService.Searcher(Integer.parseInt(user.getAgentId()),
                Integer.parseInt(user.getBranchId()), user.getAgencyCode(), user.getUserId(), user.getAgencyCurrency(),
                MDC.get(CorrelationIdFilter.MDC_KEY), user.getCountryId(), user.getBookingFrom(),
                user.getActualDecimalCount());
    }

    public static boolean sellsFlights(PortalSessionUser user) {
        return user.getProducts() != null && user.getProducts().stream()
                .anyMatch(product -> product.productId() == SupplierAccountRepository.FLIGHT_PRODUCT_ID);
    }

    /**
     * Legacy {@code mapToFlightWidget} + {@code FlightRestService.processRequestSetIntoBeanV2}: a round trip is the
     * first route and its reverse on the last route's date; multi-city is every route.
     */
    static FlightSearchQuery toQuery(SearchRequest request) {
        TripType tripType = request.tripType() == null ? null : TripType.fromLabel(request.tripType());
        if (tripType == null || request.routes() == null || request.routes().isEmpty()) {
            throw LegacyApiException.badRequest("Invalid search request");
        }
        int adults = count(request.noOfAdults());
        int children = count(request.noOfChildren());
        int infants = count(request.noOfInfants());
        if (adults < 1 || children < 0 || infants < 0 || infants > adults) {
            throw LegacyApiException.badRequest("Invalid number of passengers");
        }

        List<Route> routes = request.routes();
        LocalDate firstDate = date(routes.getFirst().dateOfJourney());
        if (firstDate == null || firstDate.isBefore(LocalDate.now())) {
            throw LegacyApiException.badRequest(MSG_INVALID_DATE);
        }
        List<FlightSearchQuery.Leg> legs = new ArrayList<>();
        switch (tripType) {
            case ONE_WAY -> legs.add(leg(routes.getFirst(), false, firstDate));
            case ROUND_TRIP -> {
                LocalDate returnDate = date(routes.getLast().dateOfJourney());
                if (returnDate == null || returnDate.isBefore(firstDate)) {
                    throw LegacyApiException.badRequest(MSG_INVALID_DATE);
                }
                legs.add(leg(routes.getFirst(), false, firstDate));
                // Legacy: the way back keeps the first route's airports but takes the last route's cabin.
                FlightSearchQuery.Leg back = leg(routes.getFirst(), true, returnDate);
                legs.add(new FlightSearchQuery.Leg(back.origin(), back.destination(), back.date(),
                        routes.getLast().cabinClass(), routes.getLast().rbd()));
            }
            case MULTI_CITY -> {
                for (Route route : routes) {
                    LocalDate date = date(route.dateOfJourney());
                    if (date == null || date.isBefore(LocalDate.now())) {
                        throw LegacyApiException.badRequest(MSG_INVALID_DATE);
                    }
                    legs.add(leg(route, false, date));
                }
            }
        }
        boolean baggageOnly = request.filters() != null && request.filters().isBaggageFareOnly();
        return new FlightSearchQuery(tripType, legs, adults, children, infants, baggageOnly,
                preferredAirlines(request));
    }

    /** Codes of {@code filters.preferAirlines} as sent (legacy {@code prefAirlines}), blanks skipped. */
    static List<String> preferredAirlines(SearchRequest request) {
        if (request.filters() == null || request.filters().preferredAirline() == null) {
            return List.of();
        }
        return request.filters().preferredAirline().stream()
                .filter(airline -> airline != null && !isBlank(airline.airlineCode()))
                .map(PreferredAirline::airlineCode)
                .toList();
    }

    private static FlightSearchQuery.Leg leg(Route route, boolean reverse, LocalDate date) {
        if (route.origins() == null || route.origins().isEmpty() || route.destination() == null
                || isBlank(route.origins().getFirst().airportCode()) || isBlank(route.destination().airportCode())) {
            throw LegacyApiException.badRequest("Invalid search request");
        }
        String origin = route.origins().getFirst().airportCode().trim().toUpperCase();
        String destination = route.destination().airportCode().trim().toUpperCase();
        return reverse
                ? new FlightSearchQuery.Leg(destination, origin, date, route.cabinClass(), route.rbd())
                : new FlightSearchQuery.Leg(origin, destination, date, route.cabinClass(), route.rbd());
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            String trimmed = value.trim();
            // dd-MM-yyyy as legacy expected; yyyy-MM-dd as the frontend model documents it.
            return trimmed.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ? LocalDate.parse(trimmed) : LocalDate.parse(trimmed, ROUTE_DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static int count(String value) {
        if (isBlank(value)) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw LegacyApiException.badRequest("Invalid number of passengers");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

package com.odeysys.portal.flight.service;

import com.odeysys.portal.flight.dto.FlightWidgetAirport;
import com.odeysys.portal.flight.dto.PreferAirline;
import com.odeysys.portal.flight.repository.FlightLookupRepository;
import com.odeysys.portal.flight.repository.FlightLookupRepository.AirportName;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Airport and airline lookups of the flight search page. Legacy built these queries by concatenating the user's
 * text into SQL; here every value is a bound parameter and LIKE wildcards in the input are escaped
 * (see {@link FlightLookupRepository}).
 */
@Service
@RequiredArgsConstructor
public class FlightLookupService {

    /** Legacy {@code OrganizationService.ALLOWED_CHARS}. */
    private static final Pattern ALLOWED = Pattern.compile("[a-zA-Z0-9()\\-_'/,. ]+");

    private final FlightLookupRepository repository;

    /**
     * Legacy {@code searchParticularAirport}: active approved airports whose code, name, country or city contains
     * the text, minus those restricted for the agency's country, newest first. Fewer than three characters
     * (spaces ignored) or other characters than legacy allowed: empty list.
     */
    public List<FlightWidgetAirport> airports(String search, int countryId) {
        if (search == null || !ALLOWED.matcher(search).matches() || search.replaceAll("\\s", "").length() < 3) {
            return List.of();
        }
        return repository.findAirports(search.toUpperCase(Locale.ROOT), countryId);
    }

    /** Legacy {@code newPreferredAirline}: active approved airlines by name; {@code includeLcc = 0} drops LCCs. */
    public List<PreferAirline> preferredAirlines(String airlineName, int includeLcc) {
        return repository.findAirlines(airlineName, includeLcc);
    }

    /** Airport and city names by airport code, for the segments of a search. */
    public Map<String, AirportName> airportNames(Collection<String> codes) {
        return repository.findAirportNames(codes);
    }

    /** Airline names by code (active rows first). */
    public Map<String, String> airlineNames(Collection<String> codes) {
        return repository.findAirlineNames(codes);
    }
}

package com.odeysys.common.flight.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One active blacklisted-flights row ({@code TT_TS_BLACKLIST_FLIGHTS}) with its places and POS countries.
 *
 * @param airlineCode     {@code TT_TS_AIRLINES.AIRLINE_CODE} of {@code AIRLINE_ID}, "" when unknown
 * @param flightNumbers   {@code FLIGHT_NO} split as legacy did; empty = every flight of the airline
 * @param byCountry       {@code IS_COUNTRY_SELECTED}: countries instead of airports
 * @param places          airports (codes) or countries (ids), with {@code source} true = origin
 * @param posCountries    {@code TT_TS_BLACKLIST_FLIGHT_COUNTRY_POS.POS_ID}
 */
public record BlackoutRule(String airlineCode, List<String> flightNumbers, LocalDateTime validFrom,
                           LocalDateTime validTo, boolean byCountry, List<BlackoutPlace> places,
                           List<String> posCountries) {
}

package com.odeysys.common.flight.model;

import java.util.List;

/**
 * An active, approved GDS deal code ({@code TT_TS_GDS_DEALCODE}) with its route places.
 *
 * @param countrySelected {@code IS_COUNTRY_SELECTED}: 1 the route is by country, 0 by airport
 * @param countries       {@code TT_TS_GDS_DEALCODE_COUNTRY} rows (id = country id, -11 = all)
 * @param airports        {@code TT_TS_GDS_DEALCODE_AIRPORT} rows (id = airport id, -11 = all)
 */
public record DealCodeRule(int dealId, int credentialId, String dealCode, Integer countrySelected,
                           List<Place> countries, List<Place> airports) {

    public DealCodeRule {
        countries = List.copyOf(countries);
        airports = List.copyOf(airports);
    }

    /** @param source {@code IS_SOURCE = 0} (origin side); @param blacklist {@code IS_BLACKLIST = 1} */
    public record Place(int id, boolean source, boolean blacklist) {
    }
}

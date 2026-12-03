package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reference data the pricing stage reads: airlines, airports, agency markups and discount offers. */
@Repository
@RequiredArgsConstructor
public class PricingDataRepository {

    private final JdbcClient jdbc;

    /** @param type {@code TT_TS_AIRLINES.AIRLINE_TYPE}: 1 GDS, 0 LCC, other both */
    public record Airline(String name, int type) {
    }

    public record Airport(String cityName, Integer countryId, String countryName) {
    }

    /** {@code TT_AGENCY_MARKUP} row joined to its airline. @param markupType 1 percentage, 0 amount */
    public record AgencyMarkup(String airlineCode, Integer markupType, BigDecimal value) {
    }

    /** {@code TT_TS_OFFERS}: shown on offers whose largest discount rule is {@code discountId}. */
    public record DiscountOffer(int offerId, Integer discountId, String imagePath, String description) {
    }

    public Map<String, Airline> airlines(Collection<String> codes) {
        Map<String, Airline> airlines = new HashMap<>();
        if (codes.isEmpty()) {
            return airlines;
        }
        jdbc.sql("""
                        SELECT UPPER(AIRLINE_CODE), AIRLINE_NAME, AIRLINE_TYPE FROM TT_TS_AIRLINES
                        WHERE AIRLINE_CODE IN (:codes) ORDER BY STATUS DESC, LAST_MOD_TIME DESC""")
                .param("codes", List.copyOf(codes))
                .query((rs, n) -> {
                    Object type = rs.getObject(3);
                    airlines.putIfAbsent(rs.getString(1), new Airline(rs.getString(2),
                            type == null ? 0 : ((Number) type).intValue()));
                    return null;
                }).list();
        return airlines;
    }

    /** Airports by code; a code missing here makes legacy drop the offer. */
    public Map<String, Airport> airports(Collection<String> codes) {
        Map<String, Airport> airports = new HashMap<>();
        if (codes.isEmpty()) {
            return airports;
        }
        jdbc.sql("""
                        SELECT a.AIRPORT_CODE, ci.CITY_NAME, a.COUNTRY_ID, co.COUNTRY_NAME
                        FROM TT_AIRPORT_DETAILS a
                        LEFT JOIN TT_CITY ci ON ci.CITY_ID = a.CITY_ID
                        LEFT JOIN TT_COUNTRY co ON co.COUNTRY_ID = a.COUNTRY_ID
                        WHERE a.AIRPORT_CODE IN (:codes) ORDER BY a.STATUS DESC, a.LAST_MOD_TIME DESC""")
                .param("codes", List.copyOf(codes))
                .query((rs, n) -> {
                    airports.putIfAbsent(rs.getString(1), new Airport(rs.getString(2), (Integer) rs.getObject(3),
                            rs.getString(4)));
                    return null;
                }).list();
        return airports;
    }

    /**
     * Legacy {@code AgentDaoImpl.fetchAgencyMarkup}, only for an active staff user ({@code isAgentExist}).
     * {@code STATUS} is not filtered, as in legacy.
     *
     * @param domOrInternational 0 domestic, 1 international
     */
    public List<AgencyMarkup> agencyMarkups(int agencyGroupId, int userId, int domOrInternational) {
        Integer staff = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AGENT_STAFF WHERE STATUS = 1 AND USER_ID = ?")
                .param(userId).query(Integer.class).single();
        if (staff == null || staff == 0) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT am.AIRLINE_CODE, amm.MARKUP_TYPE, amm.MARKUP_VALUE
                        FROM TT_AGENCY_MARKUP amm JOIN TT_TS_AIRLINES am ON am.CONTENT_ID = amm.PRODUCT_ID
                        WHERE amm.PRODUCT_REF_ID = 1 AND amm.AGENCY_ID = ? AND amm.CORPORATE_ID = -1
                          AND amm.DOM_INTERNATIONAL = ? AND amm.AGENT_ID = ?
                        ORDER BY amm.MARKUP_ID""")
                .params(agencyGroupId, domOrInternational, userId)
                .query((rs, n) -> new AgencyMarkup(rs.getString(1), (Integer) rs.getObject(2), rs.getBigDecimal(3)))
                .list();
    }

    /** Legacy {@code fetchAllActiveOffers}: validity dates were not checked. */
    public List<DiscountOffer> activeOffers() {
        return jdbc.sql("""
                        SELECT OFFER_ID, DISCOUNT_ID, IMAGE_PATH, DESCRIPTION FROM TT_TS_OFFERS
                        WHERE PRODUCT_ID = 1 AND STATUS = 1 AND APPROVAL_STATUS = 1 ORDER BY OFFER_ID""")
                .query((rs, n) -> new DiscountOffer(rs.getInt(1), (Integer) rs.getObject(2), rs.getString(3),
                        rs.getString(4)))
                .list();
    }

    public Optional<Airport> airport(String code) {
        return Optional.ofNullable(airports(List.of(code)).get(code));
    }
}

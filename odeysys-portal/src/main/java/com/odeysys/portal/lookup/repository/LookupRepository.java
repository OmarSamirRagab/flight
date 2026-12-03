package com.odeysys.portal.lookup.repository;

import com.odeysys.portal.lookup.dto.AirlineDto;
import com.odeysys.portal.lookup.dto.ResultDto;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Reference data reads of the lookup endpoints. */
@Repository
@RequiredArgsConstructor
public class LookupRepository {

    private final JdbcClient jdbc;

    /** Active, approved countries by name. */
    public List<ResultDto> findCountries() {
        return jdbc.sql("""
                        SELECT COUNTRY_ID, COUNTRY_NAME, COUNTRY_CODE FROM TT_COUNTRY
                        WHERE STATUS = 1 AND APPROVAL_STATUS = 1 ORDER BY COUNTRY_NAME ASC""")
                .query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();
    }

    /** Active states of a country; a country id of 0 or less returns every active state. */
    public List<ResultDto> findStates(int countryId) {
        String sql = "SELECT STATE_ID, STATE_NAME FROM TT_STATE WHERE STATUS = 1"
                + (countryId > 0 ? " AND COUNTRY_ID = ?" : "") + " ORDER BY STATE_NAME";
        JdbcClient.StatementSpec statement = jdbc.sql(sql);
        if (countryId > 0) {
            statement = statement.param(countryId);
        }
        return statement.query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), null)).list();
    }

    /** Active cities of a state; a state id of 0 or less returns every active city. */
    public List<ResultDto> findCities(int stateId) {
        String sql = "SELECT CITY_ID, CITY_NAME FROM TT_CITY WHERE STATUS = 1"
                + (stateId > 0 ? " AND STATE_ID = ?" : "") + " ORDER BY CITY_NAME";
        JdbcClient.StatementSpec statement = jdbc.sql(sql);
        if (stateId > 0) {
            statement = statement.param(stateId);
        }
        return statement.query((rs, i) -> new ResultDto(rs.getInt(1), rs.getString(2), null)).list();
    }

    /** All airlines by name (no status filter). */
    public List<AirlineDto> findAirlines() {
        return jdbc.sql("SELECT CONTENT_ID, AIRLINE_NAME FROM TT_TS_AIRLINES ORDER BY AIRLINE_NAME ASC")
                .query((rs, i) -> new AirlineDto(rs.getInt(1), rs.getString(2), null))
                .list();
    }

    public List<Integer> findSupplierIds(String supplierName) {
        return jdbc.sql("SELECT SUPPLIER_ID FROM TT_TS_SUPPLIER WHERE SUPPLIER_NAME = ?")
                .param(supplierName)
                .query(Integer.class)
                .list();
    }

    /** Latest active, approved terms text of a supplier for a terms event; empty string when there is none. */
    public String findFlightTerms(Integer supplierId, int pageType) {
        return jdbc.sql("""
                        SELECT term.DESCRIPTION FROM TT_TS_TERM_AND_CONDITION AS term
                        JOIN TT_TS_TNC_EVENT AS event ON event.TNC_ID = term.TNC_ID
                        WHERE term.SUPPLIER_ID = ? AND event.TNC_EVENT_ID = ? AND STATUS = 1 AND APPROVAL_STATUS = 1
                        ORDER BY term.CREATION_TIME DESC LIMIT 1""")
                .params(supplierId, pageType)
                .query(String.class)
                .optional().orElse("");
    }
}

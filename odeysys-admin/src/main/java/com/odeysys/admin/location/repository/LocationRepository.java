package com.odeysys.admin.location.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.location.dto.CityRow;
import com.odeysys.admin.location.dto.CitySearch;
import com.odeysys.admin.location.dto.CodedRow;
import com.odeysys.admin.location.dto.StateRow;
import com.odeysys.admin.location.dto.StateSearchRequest;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/** Countries, states and cities in the order they were added, currencies by name. {@code approvalUserId}: only what this user has to approve; null for all. */
@Repository
@RequiredArgsConstructor
public class LocationRepository {

    private static final String COUNTRY = " LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = x.COUNTRY_ID";
    private static final RowMapper<CodedRow> CODED_ROW = (rs, i) -> new CodedRow(rs.getInt(1), rs.getString(2),
            rs.getString(3), rs.getObject(4, Integer.class), rs.getObject(5, Integer.class));

    private final JdbcClient jdbc;

    /** Conditions on the table with the alias {@code x}. */
    private static final class Where {

        private final StringBuilder sql = new StringBuilder(" WHERE 1 = 1");
        private final List<Object> params = new ArrayList<>();

        private Where contains(String column, String text) {
            return text == null || text.isBlank() ? this : add(column + " LIKE ?", LikePattern.contains(text));
        }

        private Where id(String column, Integer id) {
            return id == null || id <= 0 ? this : add(column + " = ?", id);
        }

        private Where status(int status) {
            return status < 0 ? this : add("x.STATUS = ?", status);
        }

        private Where approver(Integer userId) {
            return userId == null ? this : add("x.APPROVAL_USER_ID = ?", userId);
        }

        private Where add(String condition, Object value) {
            sql.append(" AND ").append(condition);
            params.add(value);
            return this;
        }
    }

    public PaginatedResponse<StateRow> findStates(StateSearchRequest search, Integer approvalUserId, Page page) {
        Where where = new Where().contains("x.STATE_CODE", search.code()).contains("x.STATE_NAME", search.name())
                .status(search.status()).id("x.COUNTRY_ID", search.countryId()).approver(approvalUserId);
        return find("SELECT x.STATE_ID, x.STATE_CODE, x.STATE_NAME, c.COUNTRY_NAME, x.COUNTRY_ID, x.APPROVAL_STATUS, x.STATUS",
                "TT_STATE", COUNTRY, "x.STATE_ID", where, page,
                (rs, i) -> new StateRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, Integer.class), rs.getObject(6, Integer.class), rs.getObject(7, Integer.class)));
    }

    public PaginatedResponse<CityRow> findCities(CitySearch search, Integer approvalUserId, Page page) {
        Where where = new Where().contains("x.CITY_CODE", search.cityCode()).contains("x.CITY_NAME", search.cityName())
                .contains("x.STATE_CODE", search.stateCode()).status(search.status()).id("x.COUNTRY_ID", search.countryId())
                .id("x.STATE_ID", search.stateId()).approver(approvalUserId);
        return find("SELECT x.CITY_ID, x.CITY_NAME, c.COUNTRY_NAME, x.CITY_CODE, x.STATUS, x.APPROVAL_STATUS",
                "TT_CITY", COUNTRY, "x.CITY_ID", where, page,
                (rs, i) -> new CityRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getObject(5, Integer.class), rs.getObject(6, Integer.class)));
    }

    public PaginatedResponse<CodedRow> findCountries(String code, String name, int status, Integer approvalUserId, Page page) {
        Where where = new Where().contains("x.COUNTRY_CODE", code).contains("x.COUNTRY_NAME", name).status(status)
                .approver(approvalUserId);
        return find("SELECT x.COUNTRY_ID, x.COUNTRY_NAME, x.COUNTRY_CODE, x.STATUS, x.APPROVAL_STATUS", "TT_COUNTRY", "",
                "x.COUNTRY_ID", where, page, CODED_ROW);
    }

    public PaginatedResponse<CodedRow> findCurrencies(String code, String name, int status, Integer approvalUserId, Page page) {
        Where where = new Where().contains("x.CURRENCY_CODE", code).contains("x.CURRENCY_NAME", name).status(status)
                .approver(approvalUserId);
        return find("SELECT x.CURRENCY_ID, x.CURRENCY_NAME, x.CURRENCY_CODE, x.STATUS, x.APPROVAL_STATUS", "TT_CURRENCY", "",
                "x.CURRENCY_NAME, x.LAST_MOD_TIME DESC, x.CURRENCY_ID", where, page, CODED_ROW);
    }

    private <T> PaginatedResponse<T> find(String select, String table, String join, String order, Where where, Page page,
                                          RowMapper<T> mapper) {
        long total = jdbc.sql("SELECT COUNT(*) FROM " + table + " x" + where.sql).params(where.params).query(Long.class).single();
        List<Object> params = new ArrayList<>(where.params);
        String sql = select + " FROM " + table + " x" + join + where.sql + " ORDER BY " + order;
        sql = page.limit(sql, params);
        return new PaginatedResponse<>(jdbc.sql(sql).params(params).query(mapper).list(), total);
    }
}

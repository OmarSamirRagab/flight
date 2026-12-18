package com.odeysys.admin.branch.repository;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.branch.dto.BranchDetails;
import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.branch.dto.CountryBranch;
import com.odeysys.admin.branch.dto.CountryPos;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Organizations of type 2 ({@code TT_ORGANIZATION}) with their group; its parent is the operating country. */
@Repository
@RequiredArgsConstructor
public class BranchRepository {

    private static final String FROM = " FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID"
            + " WHERE o.ORGANIZATION_TYPE = 2";

    private final JdbcClient jdbc;

    /**
     * @param status -1 means any
     * @param userId only branches this user is assigned to; null for all
     */
    public List<BranchOption> findOptions(int status, Integer userId) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT g.GROUP_NAME, o.ORGANIZATION_ID, g.GROUP_ID" + FROM;
        if (status != -1) {
            sql += " AND o.STATUS = ?";
            params.add(status);
        }
        if (userId != null) {
            sql += " AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING m WHERE m.GROUP_ID = g.GROUP_ID AND m.USER_ID = ?)";
            params.add(userId);
        }
        return jdbc.sql(sql + " ORDER BY g.GROUP_NAME, g.GROUP_ID").params(params)
                .query((rs, i) -> new BranchOption(rs.getString(1), rs.getString(2), rs.getInt(3)))
                .list();
    }

    /** {@code scope}: the branches the user works for. */
    public Optional<BranchDetails> find(int branchId, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(branchId));
        String sql = """
                SELECT g.GROUP_ID, o.ORGANIZATION_ID, g.GROUP_NAME, o.COUNTRY_ID, c.COUNTRY_NAME, t.CITY_NAME, o.APPROVAL_STATUS
                FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID
                LEFT JOIN TT_CITY t ON t.CITY_ID = o.CITY_ID
                WHERE o.ORGANIZATION_TYPE = 2 AND g.GROUP_ID = ?""" + inScope(scope, params);
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new BranchDetails(rs.getInt(1), rs.getString(2), rs.getString(3),
                        rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getObject(7, Integer.class)))
                .optional();
    }

    public boolean exists(String code, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(code));
        String sql = "SELECT COUNT(*)" + FROM + " AND o.ORGANIZATION_ID = ?" + inScope(scope, params);
        return jdbc.sql(sql).params(params).query(Long.class).single() > 0;
    }

    private static String inScope(AgencyScope scope, List<Object> params) {
        if (scope.branchesOfUserId() == null) {
            return "";
        }
        params.add(scope.branchesOfUserId());
        return " AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING m WHERE m.GROUP_ID = g.GROUP_ID AND m.USER_ID = ?)";
    }

    /** Every branch of the operating country, whatever its status, by name. */
    public PaginatedResponse<CountryBranch> findByCountry(int operatingCountryId, Page page) {
        long total = jdbc.sql("SELECT COUNT(*)" + FROM + " AND g.PARENT_GROUP = ?").param(operatingCountryId)
                .query(Long.class).single();
        List<Object> params = new ArrayList<>(List.of(operatingCountryId));
        String sql = page.limit("""
                SELECT o.ORGANIZATION_ID, g.GROUP_NAME, c.COUNTRY_NAME, COALESCE(t.CITY_NAME, '')
                FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID
                LEFT JOIN TT_CITY t ON t.CITY_ID = o.CITY_ID
                WHERE o.ORGANIZATION_TYPE = 2 AND g.PARENT_GROUP = ? ORDER BY g.GROUP_NAME, g.GROUP_ID""", params);
        return new PaginatedResponse<>(jdbc.sql(sql).params(params)
                .query((rs, i) -> new CountryBranch(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)))
                .list(), total);
    }

    /** Approved branches of the scope grouped by their approved country, both by name. */
    public List<CountryPos> findCountryPos(AgencyScope scope) {
        List<Object> params = new ArrayList<>();
        Map<Integer, CountryPos> countries = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT c.COUNTRY_ID, c.COUNTRY_NAME, c.COUNTRY_CODE, g.GROUP_ID, g.GROUP_NAME
                        FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                        JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID
                        WHERE o.ORGANIZATION_TYPE = 2 AND o.APPROVAL_STATUS = 1 AND c.APPROVAL_STATUS = 1"""
                        + inScope(scope, params) + " ORDER BY c.COUNTRY_NAME, c.COUNTRY_ID, g.GROUP_NAME, g.GROUP_ID")
                .params(params)
                .query(rs -> {
                    int id = rs.getInt(1);
                    CountryPos country = countries.get(id);
                    if (country == null) {
                        country = new CountryPos(rs.getString(2), id, rs.getString(3), new ArrayList<>());
                        countries.put(id, country);
                    }
                    country.branches().add(new IdName(rs.getInt(4), rs.getString(5)));
                });
        return List.copyOf(countries.values());
    }

    /** Active and approved branches, by name. */
    public List<IdName> findUsableByCountries(List<Integer> countryIds) {
        return jdbc.sql("SELECT g.GROUP_ID, g.GROUP_NAME" + FROM
                        + " AND o.STATUS = 1 AND o.APPROVAL_STATUS = 1 AND g.PARENT_GROUP IN ("
                        + String.join(", ", Collections.nCopies(countryIds.size(), "?")) + ") ORDER BY g.GROUP_NAME, g.GROUP_ID")
                .params(countryIds)
                .query((rs, i) -> new IdName(rs.getInt(1), rs.getString(2)))
                .list();
    }
}

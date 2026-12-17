package com.odeysys.admin.agency.repository;

import com.odeysys.admin.agency.dto.AgencyRow;
import com.odeysys.admin.agency.dto.AgencySearchRequest;
import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.common.repository.LikePattern;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Organizations of type 3 ({@code TT_ORGANIZATION}) with their group; its parent is the branch. */
@Repository
@RequiredArgsConstructor
public class AgencyRepository {

    private static final int ANY_STATUS = -1;

    private static final String FROM = " FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID"
            + " LEFT JOIN TT_USER_GROUP b ON b.GROUP_ID = g.PARENT_GROUP"
            + " LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID"
            + " LEFT JOIN TT_CITY t ON t.CITY_ID = o.CITY_ID";

    private final JdbcClient jdbc;

    public long count(AgencySearchRequest filter, AgencyScope scope) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, scope, params);
        return jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
    }

    /** One page, or every row when {@code limit} is null; by name, or the last changed first. */
    public List<AgencyRow> search(AgencySearchRequest filter, AgencyScope scope, boolean byName, Integer limit,
                                  long offset) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT g.GROUP_ID, g.GROUP_NAME, o.ORGANIZATION_ID, c.COUNTRY_NAME, t.CITY_NAME, b.GROUP_NAME,"
                + " o.STATUS, o.APPROVAL_STATUS" + FROM + where(filter, scope, params)
                + (byName ? " ORDER BY g.GROUP_NAME, g.GROUP_ID" : " ORDER BY o.LAST_MOD_TIME DESC, g.GROUP_ID");
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new AgencyRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getObject(7, Integer.class),
                        rs.getObject(8, Integer.class)))
                .list();
    }

    private static String where(AgencySearchRequest filter, AgencyScope scope, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE o.ORGANIZATION_TYPE = 3");
        if (filter.agencyName() != null && !filter.agencyName().isBlank()) {
            where.append(" AND g.GROUP_NAME LIKE ?");
            params.add(LikePattern.contains(filter.agencyName()));
        }
        if (filter.agencyCode() != null && !filter.agencyCode().isBlank()) {
            where.append(" AND o.ORGANIZATION_ID = ?");
            params.add(filter.agencyCode());
        }
        appendIn(where, "o.COUNTRY_ID", filter.countryIds(), params);
        appendIn(where, "o.STATE_ID", filter.stateIds(), params);
        appendIn(where, "o.CITY_ID", filter.cityIds(), params);
        appendIn(where, "g.PARENT_GROUP", filter.branchIds(), params);
        if (filter.status() != ANY_STATUS) {
            where.append(" AND o.STATUS = ?");
            params.add(filter.status());
        }
        if (scope.branchesOfUserId() != null) {
            where.append(" AND g.PARENT_GROUP IN (SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)");
            params.add(scope.branchesOfUserId());
        }
        return where.toString();
    }

    private static void appendIn(StringBuilder where, String column, List<Integer> requested, List<Object> params) {
        List<Integer> ids = requested == null ? List.of() : requested.stream().filter(Objects::nonNull).toList();
        if (!ids.isEmpty()) {
            where.append(" AND ").append(column).append(" IN (")
                    .append(String.join(", ", Collections.nCopies(ids.size(), "?"))).append(")");
            params.addAll(ids);
        }
    }
}

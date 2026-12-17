package com.odeysys.admin.operatingcountry.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/** Organizations of type 1 ({@code TT_ORGANIZATION}) with their group, which holds the name. */
@Repository
@RequiredArgsConstructor
public class OperatingCountryRepository {

    private static final String FROM = " FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID";

    private final JdbcClient jdbc;

    /** Null or empty {@code name}, null {@code countryId} and null {@code approvalUserId} mean no filter; a negative status any. */
    public record Filter(String name, Integer countryId, int status, Integer approvalUserId) {
    }

    public long count(Filter filter) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, params);
        return jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
    }

    /** One page, last changed first, or every row when {@code limit} is null. */
    public List<OperatingCountryRow> search(Filter filter, Integer limit, long offset) {
        List<Object> params = new ArrayList<>();
        String sql = """
                SELECT o.GROUP_ID, g.GROUP_NAME, o.COUNTRY_ID, o.STATUS, COALESCE(c.COUNTRY_NAME, ''), cur.CURRENCY_NAME,
                    o.APPROVAL_STATUS""" + FROM
                + " LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID"
                + " LEFT JOIN TT_CURRENCY cur ON cur.CURRENCY_ID = o.CURRENCY_ID" + where(filter, params)
                + " ORDER BY o.LAST_MOD_TIME DESC, o.GROUP_ID";
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new OperatingCountryRow(rs.getInt(1), rs.getString(2), rs.getObject(3, Integer.class),
                        rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getObject(7, Integer.class),
                        rs.getString(2) + "(" + rs.getString(5) + ")"))
                .list();
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE o.ORGANIZATION_TYPE = 1");
        if (filter.name() != null && !filter.name().isEmpty()) {
            where.append(" AND g.GROUP_NAME LIKE ?");
            params.add(LikePattern.contains(filter.name()));
        }
        if (filter.countryId() != null && filter.countryId() > 0) {
            where.append(" AND o.COUNTRY_ID = ?");
            params.add(filter.countryId());
        }
        if (filter.status() > -1) {
            where.append(" AND o.STATUS = ?");
            params.add(filter.status());
        }
        if (filter.approvalUserId() != null) {
            where.append(" AND o.APPROVAL_USER_ID = ?");
            params.add(filter.approvalUserId());
        }
        return where.toString();
    }
}

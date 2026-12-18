package com.odeysys.admin.operatingcountry.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryDetails;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRequest;
import com.odeysys.admin.operatingcountry.dto.OperatingCountryRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Organizations of type 1 ({@code TT_ORGANIZATION}) with their group, which holds the name. */
@Repository
@RequiredArgsConstructor
public class OperatingCountryRepository {

    private static final String FROM = " FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID";

    private final JdbcClient jdbc;

    /** Null or empty {@code name}, null {@code countryId} and null {@code approvalUserId} mean no filter; a negative status any. */
    public record Filter(String name, Integer countryId, int status, Integer approvalUserId) {
    }

    /** {@code signedBy}: null while it waits for approval. */
    public record Decision(int approvalStatus, int status, String remarks, Integer signedBy) {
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

    public Optional<OperatingCountryDetails> find(int id) {
        return jdbc.sql("""
                        SELECT o.GROUP_ID, g.GROUP_NAME, o.COUNTRY_ID, o.CURRENCY_ID, COALESCE(o.APPROVAL_REMARKS, ''),
                            c.COUNTRY_NAME, cur.CURRENCY_NAME""" + FROM
                        + " LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID"
                        + " LEFT JOIN TT_CURRENCY cur ON cur.CURRENCY_ID = o.CURRENCY_ID"
                        + " WHERE o.ORGANIZATION_TYPE = 1 AND o.GROUP_ID = ?")
                .param(id)
                .query((rs, i) -> new OperatingCountryDetails(rs.getInt(1), rs.getString(2), rs.getObject(3, Integer.class),
                        rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getString(7)))
                .optional();
    }

    /** Whether another organization that is not rejected has the name; as in legacy, branches and agencies count too. */
    public boolean nameTaken(String name, Integer exceptId) {
        return jdbc.sql("SELECT COUNT(*)" + FROM + " WHERE g.GROUP_NAME = ? AND o.APPROVAL_STATUS <> 2 AND g.GROUP_ID <> ?")
                .param(name).param(exceptId == null ? 0 : exceptId)
                .query(Long.class).single() > 0;
    }

    /** False when there is no such operating country. */
    public boolean lock(int id) {
        return jdbc.sql("SELECT GROUP_ID FROM TT_ORGANIZATION WHERE ORGANIZATION_TYPE = 1 AND GROUP_ID = ? FOR UPDATE")
                .param(id).query(Integer.class).optional().isPresent();
    }

    /** The counter of legacy's {@code GET_SEQ_VALUE} procedure, which commits and does not lock. */
    public String nextCode() {
        long next = jdbc.sql("SELECT SEQ_VALUE FROM TAB_SEQUENCE_MANAGER WHERE SEQ_NAME = 'COM' FOR UPDATE")
                .query(Long.class).single() + 1;
        jdbc.sql("UPDATE TAB_SEQUENCE_MANAGER SET SEQ_VALUE = ? WHERE SEQ_NAME = 'COM'").param(next).update();
        return "COM" + next;
    }

    public int insertGroup(String name, int siteId, int userId) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_USER_GROUP (SITE_ID, GROUP_NAME, GROUP_LEVEL, PARENT_GROUP, STATUS, CREATION_TIME,
                            CREATED_BY, LAST_UPDATED_BY)
                        VALUES (?, ?, 2, 0, 0, ?, ?, ?)""")
                .param(siteId).param(name).param(LocalDateTime.now()).param(userId).param(userId)
                .update(key, "GROUP_ID");
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    public void insertOrganization(String code, int id, OperatingCountryRequest request, int approver, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, COUNTRY_ID, CURRENCY_ID, ORGANIZATION_TYPE,
                            STATUS, APPROVAL_STATUS, APPROVAL_USER_ID, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, 1, 0, 0, ?, ?, ?, ?, ?)""")
                .param(code).param(id).param(request.countryId()).param(request.currencyId()).param(approver)
                .param(userId).param(userId).param(now).param(now)
                .update();
    }

    /**
     * Gives a country that has no airlines yet every usable airline in its three lists: the country part of legacy's
     * {@code AIRLINE_MAP_PRC} procedure.
     */
    public void mapAirlines(int countryId) {
        boolean mapped = jdbc.sql("SELECT COUNT(*) FROM TT_TS_AIRLINE_COUNTRY WHERE COUNTRY_ID = ?").param(countryId)
                .query(Long.class).single() > 0;
        if (!mapped) {
            jdbc.sql("""
                            INSERT INTO TT_TS_AIRLINE_COUNTRY (CONTENT_ID, COUNTRY_ID, SEQUENCE)
                            SELECT a.CONTENT_ID, ?, s.SEQ FROM TT_TS_AIRLINES a
                            CROSS JOIN (SELECT 1 AS SEQ UNION SELECT 2 UNION SELECT 3) s
                            WHERE a.APPROVAL_STATUS = 1 AND a.STATUS = 1""")
                    .param(countryId).update();
        }
    }

    public void updateGroup(int id, String name, int userId) {
        jdbc.sql("UPDATE TT_USER_GROUP SET GROUP_NAME = ?, STATUS = 0, LAST_UPDATED_BY = ? WHERE GROUP_ID = ?")
                .param(name).param(userId).param(id).update();
    }

    /** A null country or currency keeps the stored one. */
    public void updateOrganization(int id, Integer countryId, Integer currencyId, Integer approver, int userId) {
        jdbc.sql("""
                        UPDATE TT_ORGANIZATION SET COUNTRY_ID = COALESCE(?, COUNTRY_ID), CURRENCY_ID = COALESCE(?, CURRENCY_ID),
                            APPROVAL_USER_ID = ?, LAST_UPDATED_BY = ?
                        WHERE GROUP_ID = ?""")
                .param(countryId).param(currencyId).param(approver).param(userId).param(id)
                .update();
    }

    public void decide(int id, Decision decision) {
        LocalDateTime now = LocalDateTime.now();
        Integer signedBy = decision.signedBy();
        jdbc.sql("""
                        UPDATE TT_ORGANIZATION SET APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?, APPROVAL_DATE = ?,
                            APPROVAL_BY = ?, LAST_MOD_TIME = ?, TRANSACTION_ID = ?, POS_OBJECT_ID = ORGANIZATION_ID
                        WHERE GROUP_ID = ?""")
                .param(decision.approvalStatus()).param(decision.status()).param(decision.remarks())
                .param(signedBy == null ? null : now).param(signedBy == null ? 0 : signedBy)
                .param(now).param(System.currentTimeMillis()).param(id)
                .update();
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

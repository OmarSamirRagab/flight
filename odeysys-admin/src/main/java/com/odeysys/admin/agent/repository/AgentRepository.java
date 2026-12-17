package com.odeysys.admin.agent.repository;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.agent.dto.AgentRow;
import com.odeysys.admin.common.repository.LikePattern;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Agents: {@code TT_USER} of type 3, in the group of their agency ({@code TT_GROUP_USER_MAPPING}). Those the agency
 * created have a {@code TT_TS_AGENT_STAFF} row; the agency's owner has none.
 */
@Repository
@RequiredArgsConstructor
public class AgentRepository {

    private static final String AGENTS = " FROM TT_USER u LEFT JOIN TT_TS_AGENT_STAFF s ON s.USER_ID = u.USER_ID"
            + " WHERE u.USER_TYPE = 3";
    private static final String IN_AGENCY = " AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING m"
            + " JOIN TT_ORGANIZATION o ON o.GROUP_ID = m.GROUP_ID JOIN TT_USER_GROUP g ON g.GROUP_ID = m.GROUP_ID"
            + " WHERE m.USER_ID = u.USER_ID AND o.ORGANIZATION_TYPE = 3";

    private final JdbcClient jdbc;

    /** {@code agencyId} is the agency's group; the other values are optional. */
    public record AgentFilter(int agencyId, String name, String phone, String email) {
    }

    /** {@code userName} is {@code <agency code>:<e-mail>}. */
    public record AgentRecord(String userName, String name, String email, String phone, boolean agencyOwner) {
    }

    // ---------------------------------------------------------------- read

    public long count(AgentFilter filter, AgencyScope scope) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, scope, params);
        return jdbc.sql("SELECT COUNT(*)" + AGENTS + where).params(params).query(Long.class).single();
    }

    /** Owners first, then admins, then agents. One page, or every row when {@code limit} is null. */
    public List<AgentRow> search(AgentFilter filter, AgencyScope scope, Integer limit, long offset) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT u.USER_ID, u.FIRST_NAME, u.MOBILE_NUMBER, u.EMAIL, s.JOINING_DATE, s.POSITION,"
                + " COALESCE(s.STATUS, u.USER_STATUS), s.CREDIT_LIMIT, s.ADDRESS,"
                + " (SELECT l.AMOUNT FROM TT_TS_AGENT_CREDIT_LIMIT_SETTINGS l WHERE l.AGENT_ID = u.USER_ID"
                + " ORDER BY l.SEQUENCE LIMIT 1)"
                + AGENTS + where(filter, scope, params) + " ORDER BY s.POSITION, u.USER_ID";
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> {
                    Date joined = rs.getDate(5);
                    return new AgentRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            joined == null ? null : joined.toLocalDate().toString(), position(rs.getString(6)),
                            rs.getInt(7), creditLimit(rs.getString(8)), rs.getLong(10), "", rs.getString(9));
                })
                .list();
    }

    private static String where(AgentFilter filter, AgencyScope scope, List<Object> params) {
        StringBuilder where = new StringBuilder(IN_AGENCY).append(" AND m.GROUP_ID = ?");
        params.add(filter.agencyId());
        appendBranches(where, scope, params);
        where.append(")");
        if (filter.name() != null && !filter.name().isBlank()) {
            where.append(" AND u.FIRST_NAME LIKE ?");
            params.add(LikePattern.contains(filter.name()));
        }
        if (filter.email() != null && !filter.email().isBlank()) {
            where.append(" AND u.EMAIL = ?");
            params.add(filter.email());
        }
        if (filter.phone() != null && !filter.phone().isBlank()) {
            where.append(" AND u.MOBILE_NUMBER LIKE ?");
            params.add(LikePattern.contains(filter.phone()));
        }
        return where.toString();
    }

    private static void appendBranches(StringBuilder where, AgencyScope scope, List<Object> params) {
        if (scope.branchesOfUserId() != null) {
            where.append(" AND g.PARENT_GROUP IN (SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)");
            params.add(scope.branchesOfUserId());
        }
    }

    /** Empty when there is no such agent, or the scope does not include their agency. */
    public Optional<AgentRecord> find(int id, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(id));
        StringBuilder where = new StringBuilder(" AND u.USER_ID = ?");
        if (scope.branchesOfUserId() != null) {
            where.append(IN_AGENCY);
            appendBranches(where, scope, params);
            where.append(")");
        }
        return jdbc.sql("SELECT u.USER_ALIAS, u.FIRST_NAME, u.EMAIL, u.MOBILE_NUMBER, s.USER_ID IS NULL" + AGENTS + where)
                .params(params)
                .query((rs, i) -> new AgentRecord(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getBoolean(5)))
                .optional();
    }

    public boolean userNameTaken(String userName, int exceptId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_USER WHERE USER_ALIAS = ? AND USER_ID <> ?")
                .param(userName).param(exceptId).query(Long.class).single() > 0;
    }

    private static String position(String value) {
        return switch (value) {
            case "0" -> "Admin";
            case "1" -> "Agent";
            case null, default -> "Agency Owner";
        };
    }

    private static int creditLimit(String value) {
        return switch (value) {
            case "0" -> 0;
            case "1" -> 1;
            case null, default -> 2;
        };
    }

    // ---------------------------------------------------------------- write

    /** {@code DISABLE_SIGNIN} stays: it follows the approval of the agency. */
    public void updateStatus(int id, int status) {
        jdbc.sql("UPDATE TT_TS_AGENT_STAFF SET STATUS = ? WHERE USER_ID = ?").param(status).param(id).update();
        jdbc.sql("UPDATE TT_USER SET USER_STATUS = ?, LAST_MOD_TIME = ? WHERE USER_ID = ?")
                .param(status).param(LocalDateTime.now()).param(id).update();
    }

    public void updateUser(int id, String userName, String email, String phone) {
        jdbc.sql("UPDATE TT_USER SET USER_ALIAS = ?, EMAIL = ?, MOBILE_NUMBER = ?, LAST_MOD_TIME = ? WHERE USER_ID = ?")
                .param(userName).param(email).param(phone).param(LocalDateTime.now()).param(id).update();
    }

    /** The agency's own copy of the contact data, shown in the portal. */
    public void updateStaffContact(int id, String email, String phoneCode, String phoneNumber) {
        jdbc.sql("UPDATE TT_TS_AGENT_STAFF SET PRIMARY_EMAIL = ?, PRIMARY_PHONE_CODE = ?, PRIMARY_PHONE = ? WHERE USER_ID = ?")
                .param(email).param(phoneCode).param(phoneNumber).param(id).update();
    }

    public void updateOwnerContact(String agencyCode, String email, String phone) {
        jdbc.sql("UPDATE TT_ORG_CONTACTS SET EMAIL = ?, PHONE = ? WHERE ORGANIZATION_ID = ? AND IS_AGENCY_OWNER = 1")
                .param(email).param(phone).param(agencyCode).update();
    }
}

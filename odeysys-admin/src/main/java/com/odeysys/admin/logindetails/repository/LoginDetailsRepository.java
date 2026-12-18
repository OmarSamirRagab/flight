package com.odeysys.admin.logindetails.repository;

import com.odeysys.admin.agency.model.AgencyScope;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.logindetails.dto.LoginDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** The portal's logins ({@code TT_AGENT_LOGIN_DETAILS}). Read only. */
@Repository
@RequiredArgsConstructor
public class LoginDetailsRepository {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final JdbcClient jdbc;

    /** Empty lists do not filter; both days are included. */
    public record Filter(List<Integer> agencyIds, List<Integer> agentIds, LocalDate from, LocalDate to, AgencyScope scope) {
    }

    public long countAgents(Filter filter) {
        return count("SELECT COUNT(DISTINCT d.AGENT_ID)", filter);
    }

    public long countLogins(Filter filter) {
        return count("SELECT COUNT(*)", filter);
    }

    private long count(String select, Filter filter) {
        List<Object> params = new ArrayList<>();
        return jdbc.sql(select + " FROM TT_AGENT_LOGIN_DETAILS d" + where(filter, params)).params(params)
                .query(Long.class).single();
    }

    /** Logins per agent, by agency and agent; the names are those of the agent's last login. */
    public List<LoginDetails> findAgents(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT l.AGENCY_NAME, l.AGENCY_CODE, l.AGENT_NAME, s.LOGINS FROM (SELECT COUNT(*) AS LOGINS,"
                + " MAX(d.ID) AS LAST_ID FROM TT_AGENT_LOGIN_DETAILS d" + where(filter, params) + " GROUP BY d.AGENT_ID) s"
                + " JOIN TT_AGENT_LOGIN_DETAILS l ON l.ID = s.LAST_ID ORDER BY l.AGENCY_NAME, l.AGENT_NAME, l.ID";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> new LoginDetails(rs.getString(1), rs.getString(2), rs.getString(3), null, null, rs.getLong(4),
                        null))
                .list();
    }

    /** Every login, newest first. */
    public List<LoginDetails> findLogins(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT d.AGENCY_NAME, d.AGENCY_CODE, d.AGENT_NAME, d.LOGIN_TIME, d.IP_ADDRESS FROM TT_AGENT_LOGIN_DETAILS d"
                + where(filter, params) + " ORDER BY d.LOGIN_TIME DESC, d.ID DESC";
        return jdbc.sql(page.limit(sql, params)).params(params)
                .query((rs, i) -> {
                    LocalDateTime time = rs.getObject(4, LocalDateTime.class);
                    return new LoginDetails(rs.getString(1), rs.getString(2), rs.getString(3), time.toLocalDate().toString(),
                            time.format(TIME), null, rs.getString(5));
                })
                .list();
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder sql = new StringBuilder(" WHERE d.LOGIN_TIME >= ? AND d.LOGIN_TIME < ?");
        params.add(filter.from().atStartOfDay());
        params.add(filter.to().plusDays(1).atStartOfDay());
        in(sql, params, "d.AGENCY_ID", filter.agencyIds());
        in(sql, params, "d.AGENT_ID", filter.agentIds());
        if (filter.scope().branchesOfUserId() != null) {
            sql.append(" AND d.AGENCY_ID IN (SELECT g.GROUP_ID FROM TT_USER_GROUP g")
                    .append(" JOIN TT_GROUP_USER_MAPPING m ON m.GROUP_ID = g.PARENT_GROUP WHERE m.USER_ID = ?)");
            params.add(filter.scope().branchesOfUserId());
        }
        return sql.toString();
    }

    private static void in(StringBuilder sql, List<Object> params, String column, List<Integer> ids) {
        if (!ids.isEmpty()) {
            sql.append(" AND ").append(column).append(" IN (")
                    .append(String.join(", ", ids.stream().map(id -> "?").toList())).append(')');
            params.addAll(ids);
        }
    }
}

package com.odeysys.portal.setting.agent.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** SQL of {@code GET /v2/agents}: the agency's admins and agents. */
@Repository
@RequiredArgsConstructor
public class AgencyStaffRepository {

    private final JdbcClient jdbc;

    public record StaffRow(int userId, String name, String position) {
    }

    /** Admins (position 0) and agents (position 1) of the agency group. */
    public List<StaffRow> findAdminsAndAgents(int group) {
        return jdbc.sql("""
                        SELECT C.USER_ID, C.FIRST_NAME, B.POSITION
                        FROM TT_TS_AGENT_STAFF B JOIN TT_USER C ON C.USER_ID = B.USER_ID
                        WHERE B.ORGANIZATION_ID = ? AND B.POSITION IN ('0', '1')""")
                .param(group)
                .query((rs, i) -> new StaffRow(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();
    }
}

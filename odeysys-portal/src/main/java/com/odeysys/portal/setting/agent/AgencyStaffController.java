package com.odeysys.portal.setting.agent;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.session.AgentRoles;
import com.odeysys.portal.auth.session.PortalSessionUser;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * {@code GET /v2/agents?userId}: the agency's admins and agents, for "booked by" filters. Port of legacy
 * {@code CommonControllerV2}: a plain agent sees only themself. Fixed against legacy: {@code userId} must belong to
 * the caller's agency (legacy listed any agency's staff for any id).
 */
@RestController
@RequiredArgsConstructor
public class AgencyStaffController {

    private final JdbcClient jdbc;

    @JsonPropertyOrder({"userId", "agentName"})
    public record StaffMember(int userId, String agentName) {
    }

    @GetMapping("/v2/agents")
    public List<StaffMember> agents(@AuthenticationPrincipal PortalSessionUser user, @RequestParam Integer userId) {
        int group = Integer.parseInt(user.getAgentId());
        record Row(int userId, String name, String position) {
        }
        List<Row> staff = jdbc.sql("""
                        SELECT C.USER_ID, C.FIRST_NAME, B.POSITION
                        FROM TT_TS_AGENT_STAFF B JOIN TT_USER C ON C.USER_ID = B.USER_ID
                        WHERE B.ORGANIZATION_ID = ? AND B.POSITION IN ('0', '1')""")
                .param(group)
                .query((rs, i) -> new Row(rs.getInt(1), rs.getString(2), rs.getString(3)))
                .list();
        if (!userId.equals(user.getUserId()) && staff.stream().noneMatch(row -> row.userId() == userId)) {
            throw new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED);
        }
        return staff.stream()
                .filter(row -> staff.stream().noneMatch(r -> r.userId() == userId && "1".equals(r.position()))
                        || row.userId() == userId)
                .map(row -> new StaffMember(row.userId(), row.name()))
                .toList();
    }
}

package com.odeysys.portal.setting.agent.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.setting.agent.dto.StaffMember;
import com.odeysys.portal.setting.agent.repository.AgencyStaffRepository;
import com.odeysys.portal.setting.agent.repository.AgencyStaffRepository.StaffRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * The agency's admins and agents, for "booked by" filters. Port of legacy {@code CommonControllerV2}: a plain agent
 * sees only themself. Fixed against legacy: {@code userId} must belong to the caller's agency (legacy listed any
 * agency's staff for any id).
 */
@Service
@RequiredArgsConstructor
public class AgencyStaffService {

    private final AgencyStaffRepository repository;

    public List<StaffMember> agents(PortalSessionUser user, Integer userId) {
        int group = Integer.parseInt(user.getAgentId());
        List<StaffRow> staff = repository.findAdminsAndAgents(group);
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

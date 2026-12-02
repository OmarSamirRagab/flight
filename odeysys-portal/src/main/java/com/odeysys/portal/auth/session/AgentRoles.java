package com.odeysys.portal.auth.session;

import com.odeysys.common.error.legacy.LegacyErrorModelException;

/**
 * Agency staff positions ({@code TT_TS_AGENT_STAFF.POSITION}): 0 = admin, 1 = agent, 2 = other. Plain agents may not
 * change agency settings or manage staff; legacy enforced this with {@code AgentSettingsUserSecurityInterceptor} on its
 * older screens but not on the v2 endpoints, which this port restores.
 */
public final class AgentRoles {

    public static final int POSITION_ADMIN = 0;
    public static final int POSITION_AGENT = 1;
    public static final String ACCESS_DENIED = "Access denied: You are not authorized to perform this action.";

    private AgentRoles() {
    }

    public static boolean isPlainAgent(PortalSessionUser user) {
        return user.getAgentType() == POSITION_AGENT;
    }

    /** 401 in the legacy {@code ErrorModel} format for plain agents. */
    public static void requireAgencyManager(PortalSessionUser user) {
        if (isPlainAgent(user)) {
            throw new LegacyErrorModelException(401, ACCESS_DENIED);
        }
    }
}

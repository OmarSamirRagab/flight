package com.odeysys.admin.auth.model;

import com.odeysys.common.security.SessionUser;
import lombok.Builder;
import lombok.Value;

import java.util.List;

/**
 * The logged-in admin user, stored in the HttpSession under {@code LOGGEDIN_USER}. Field names follow legacy
 * {@code com.tt.nc.user.model.session.UserSessionBean} as filled by {@code UserUtil.fillSessionbean}; only what login
 * fills and later features read is ported. Add fields here (operating countries, assigned branch countries, ...) as
 * the features that read them are ported.
 */
@Value
@Builder
public class AdminSessionUser implements SessionUser {

    /** Spring Security role of every admin session (paths of the admin app need it). */
    public static final String ROLE = "ADMIN";

    private static final String[] ROLES = {ROLE};

    Integer userId;
    /** {@code TT_USER.USER_TYPE}: 1 super admin, 2 company staff, 4 branch staff, ... (3, agents, cannot log in). */
    int userType;
    /** The login name ({@code TT_USER.USER_ALIAS}); legacy field {@code user_alias}. */
    String userAlias;
    /** "first last", built like legacy (a null last name prints as "null"). */
    String userName;
    String email;
    Integer importPnr;
    Integer approvalId;
    String clientIp;
    /** Legacy default site when the login form sends none: "1_techtree". */
    int siteId;
    String siteName;
    /** Role names of {@code TT_TS_USER_ROLE_MAP} (legacy {@code userRoles}). */
    List<String> userRoles;

    @Override
    public String[] getRoles() {
        return ROLES.clone();
    }
}

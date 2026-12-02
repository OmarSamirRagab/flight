package com.odeysys.common.security;

import java.io.Serializable;

/**
 * What every app stores under {@link SessionAttributes#LOGGEDIN_USER}. The portal stores an agent, the admin app
 * will store an admin user; both expose at least the user id so the shared session check can re-validate it.
 */
public interface SessionUser extends Serializable {

    Integer getUserId();

    /** Spring Security role names (without the "ROLE_" prefix), e.g. "AGENT". */
    String[] getRoles();
}

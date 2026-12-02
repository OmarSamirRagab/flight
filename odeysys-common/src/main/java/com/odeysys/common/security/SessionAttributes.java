package com.odeysys.common.security;

/** HttpSession attribute names; the first two are identical to legacy. */
public final class SessionAttributes {

    /** The logged-in {@link SessionUser}. */
    public static final String LOGGEDIN_USER = "LOGGEDIN_USER";

    /** {@code TT_USER.LAST_MODIFIED_PASS_TIME} at login; a password change after that ends the session. */
    public static final String LAST_MODIFIED_PASS_DATE = "lastModifiedPassDate";

    /**
     * User id that passed the password check and must now pass OTP. The OTP endpoints only accept this user, so
     * the OTP code cannot replace the password (legacy trusted the user id sent by the client).
     */
    public static final String OTP_PENDING_USER_ID = "otpPendingUserId";

    /**
     * User id whose correct but expired password was just entered at login; only this user can set a new password
     * through changeExpiredPasswordAction. Replaces legacy's {@code userId} + plaintext {@code oldPassword} attributes.
     */
    public static final String EXPIRED_PASSWORD_USER_ID = "expiredPasswordUserId";

    private SessionAttributes() {
    }
}

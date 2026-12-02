package com.odeysys.common.error.legacy;

/** Legacy contract: answered 403 with the bare message as a plain-text body (not JSON). */
public class PasswordExpiredException extends LegacyPlainTextException {

    public PasswordExpiredException(String message) {
        super(403, message);
    }
}

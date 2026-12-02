package com.odeysys.common.error.legacy;

/**
 * Legacy errors answered with the bare message as a plain-text body (not JSON): {@code AuthenticationException}
 * (401) and {@code PasswordExpiredException} (403) in the old code.
 */
public class LegacyPlainTextException extends RuntimeException {

    private final int status;

    public LegacyPlainTextException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static LegacyPlainTextException unauthorized(String message) {
        return new LegacyPlainTextException(401, message);
    }

    public int getStatus() {
        return status;
    }
}

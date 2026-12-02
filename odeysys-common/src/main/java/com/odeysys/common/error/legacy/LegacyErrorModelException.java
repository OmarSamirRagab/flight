package com.odeysys.common.error.legacy;

/**
 * Legacy errors answered with {@code com.tt.exception.dto.ErrorModel}:
 * {@code {"errorCode":<status>,"typeCode":null,"message":"...","technical":null}} (e.g. {@code UnAuthorizedException}).
 */
public class LegacyErrorModelException extends RuntimeException {

    public static final String NOT_AUTHORIZED = "Error! This user is not authorized";

    private final int status;

    public LegacyErrorModelException(int status, String message) {
        super(message);
        this.status = status;
    }

    public static LegacyErrorModelException unauthorized() {
        return new LegacyErrorModelException(401, NOT_AUTHORIZED);
    }

    public int getStatus() {
        return status;
    }
}

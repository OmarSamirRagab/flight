package com.odeysys.common.error.legacy;

/**
 * Legacy errors answered with {@code com.tt.exception.dto.ErrorModel}:
 * {@code {"errorCode":<status>,"typeCode":null,"message":"...","technical":null}} (e.g. {@code UnAuthorizedException}),
 * with a {@code typeCode} for business errors such as {@code CConflictException(msg, "FC-001")}.
 */
public class LegacyErrorModelException extends RuntimeException {

    public static final String NOT_AUTHORIZED = "Error! This user is not authorized";

    private final int status;
    private final String typeCode;

    public LegacyErrorModelException(int status, String message) {
        this(status, message, null);
    }

    /** @param typeCode legacy {@code BusinessErrorCode} (e.g. {@code FC-001}), or null */
    public LegacyErrorModelException(int status, String message, String typeCode) {
        super(message);
        this.status = status;
        this.typeCode = typeCode;
    }

    public static LegacyErrorModelException unauthorized() {
        return new LegacyErrorModelException(401, NOT_AUTHORIZED);
    }

    public int getStatus() {
        return status;
    }

    public String getTypeCode() {
        return typeCode;
    }
}

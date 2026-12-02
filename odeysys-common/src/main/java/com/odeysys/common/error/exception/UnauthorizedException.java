package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class UnauthorizedException extends AppException {

    public UnauthorizedException(String message) {
        super(CommonErrorCode.UNAUTHORIZED, message);
    }

    public UnauthorizedException(ErrorCode code, String message) {
        super(code, message);
    }

    public UnauthorizedException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

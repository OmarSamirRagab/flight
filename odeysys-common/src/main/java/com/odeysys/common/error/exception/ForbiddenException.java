package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class ForbiddenException extends AppException {

    public ForbiddenException(String message) {
        super(CommonErrorCode.FORBIDDEN, message);
    }

    public ForbiddenException(ErrorCode code, String message) {
        super(code, message);
    }

    public ForbiddenException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class TooManyRequestsException extends AppException {

    public TooManyRequestsException(String message) {
        super(CommonErrorCode.TOO_MANY_REQUESTS, message);
    }

    public TooManyRequestsException(ErrorCode code, String message) {
        super(code, message);
    }

    public TooManyRequestsException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class ServiceUnavailableException extends AppException {

    public ServiceUnavailableException(String message) {
        super(CommonErrorCode.SERVICE_UNAVAILABLE, message);
    }

    public ServiceUnavailableException(ErrorCode code, String message) {
        super(code, message);
    }

    public ServiceUnavailableException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

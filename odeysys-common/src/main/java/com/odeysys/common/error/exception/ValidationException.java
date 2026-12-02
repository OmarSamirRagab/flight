package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class ValidationException extends AppException {

    public ValidationException(String message) {
        super(CommonErrorCode.VALIDATION_FAILED, message);
    }

    public ValidationException(ErrorCode code, String message) {
        super(code, message);
    }

    public ValidationException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

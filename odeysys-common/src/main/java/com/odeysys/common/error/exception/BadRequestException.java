package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class BadRequestException extends AppException {

    public BadRequestException(String message) {
        super(CommonErrorCode.BAD_REQUEST, message);
    }

    public BadRequestException(ErrorCode code, String message) {
        super(code, message);
    }

    public BadRequestException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

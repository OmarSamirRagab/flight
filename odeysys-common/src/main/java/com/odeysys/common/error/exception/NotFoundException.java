package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class NotFoundException extends AppException {

    public NotFoundException(String message) {
        super(CommonErrorCode.NOT_FOUND, message);
    }

    public NotFoundException(ErrorCode code, String message) {
        super(code, message);
    }

    public NotFoundException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

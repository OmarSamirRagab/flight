package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;
import com.odeysys.common.error.api.ErrorCode;

public class InternalServerException extends AppException {

    public InternalServerException(String message) {
        super(CommonErrorCode.INTERNAL_ERROR, message);
    }

    public InternalServerException(ErrorCode code, String message) {
        super(code, message);
    }

    public InternalServerException(ErrorCode code, String message, Throwable cause) {
        super(code, message, cause);
    }
}

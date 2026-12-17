package com.odeysys.common.error.exception;

import com.odeysys.common.error.api.CommonErrorCode;

/** 410: what the request refers to existed, but has expired or was used up. */
public class GoneException extends AppException {

    public GoneException(String message) {
        super(CommonErrorCode.GONE, message);
    }
}

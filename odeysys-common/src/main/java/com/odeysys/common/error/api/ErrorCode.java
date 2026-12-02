package com.odeysys.common.error.api;

/** A machine-readable error code plus the HTTP status it maps to. */
public interface ErrorCode {

    String code();

    int httpStatus();
}

package com.odeysys.common.reissue;

import com.odeysys.common.error.api.ErrorCode;

/** Legacy {@code ReissueErrorCode}: reissue errors with their own machine-readable code. */
public enum ReissueErrorCode implements ErrorCode {
    /** Cache-offer did not get exactly one offer. */
    REISSUE_CACHE_OFFER_CARDINALITY(400);

    private final int httpStatus;

    ReissueErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}

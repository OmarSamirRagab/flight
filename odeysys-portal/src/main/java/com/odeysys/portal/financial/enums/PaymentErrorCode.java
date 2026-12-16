package com.odeysys.portal.financial.enums;

import com.odeysys.common.error.api.ErrorCode;

/** Payment error codes the frontend acts on. */
public enum PaymentErrorCode implements ErrorCode {

    /** The bank charge % changed after the page loaded it: nothing was charged, the page reloads the methods. */
    BANK_CHARGE_CHANGED(409);

    private final int httpStatus;

    PaymentErrorCode(int httpStatus) {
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

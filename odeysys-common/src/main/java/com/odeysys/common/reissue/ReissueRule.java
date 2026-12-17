package com.odeysys.common.reissue;

import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;

import java.util.function.Function;

/** Legacy {@code ReissueRule}: whether a booking may be auto reissued, or the first rule it fails. */
public enum ReissueRule {
    REISSUABLE(null, null),
    NOT_BOOKED(ConflictException::new, "Only a booked booking can be reissued."),
    NOT_ONLINE(ConflictException::new, "Only an online booking can be reissued."),
    NOT_TICKETED_DOCUMENT(ConflictException::new, "Only a ticketed booking can be reissued."),
    ALREADY_REISSUED(ConflictException::new,
            "This booking has already been reissued, open the booking it was reissued into."),
    ALREADY_REFUNDED(ConflictException::new, "This booking has an online refund, so it cannot be reissued."),
    OPEN_REQUEST(ConflictException::new, "This booking has an open request, close it before reissuing."),
    NO_CREDENTIAL(ConflictException::new, "This booking has no credential to reissue, contact the admin."),
    CREDENTIAL_NOT_ALLOWED(ForbiddenException::new,
            "This booking's credential is not allowed to reissue, contact the admin."),
    AUTO_REISSUE_DISABLED(ForbiddenException::new, "Auto reissue is currently disabled.");

    private final Function<String, AppException> exception;
    private final String message;

    ReissueRule(Function<String, AppException> exception, String message) {
        this.exception = exception;
        this.message = message;
    }

    public String message() {
        return message;
    }

    public boolean isReissuable() {
        return this == REISSUABLE;
    }

    public AppException toException() {
        if (isReissuable()) {
            throw new IllegalStateException("a reissuable booking has no rejection");
        }
        return exception.apply(message);
    }
}

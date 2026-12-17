package com.odeysys.common.bookingdetails.dto;

/**
 * Legacy {@code ErrorResponse}, the answer of release PNR and of the document mails: always HTTP 200, the page reads
 * {@code haveError} or {@code status}, and {@code message}.
 *
 * @param status 200 or 401 for a mail, 0 for release PNR
 */
public record ActionResponse(String dateTime, int status, String error, String code, String message, String url,
                             boolean haveError) {

    public static ActionResponse of(int status, String message, boolean haveError) {
        return new ActionResponse(null, status, null, null, message, null, haveError);
    }
}

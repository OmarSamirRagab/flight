package com.odeysys.common.bookingdetails.client;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/** Tells a call that certainly cancelled nothing from one that may have; shared with the connectors of other modules. */
public final class CallFailure {

    /** The service gave up waiting for the supplier. */
    private static final Set<Integer> GAVE_UP = Set.of(408, 502, 503, 504);

    private CallFailure() {
    }

    /**
     * @param status      HTTP status, 0 without an answer
     * @param namedError  the body names the error, so the service knows that the call failed
     */
    public static SupplierAnswer classify(int status, boolean namedError, String message, Throwable cause) {
        boolean refused = status == 0 ? neverSent(cause)
                : status >= 400 && !GAVE_UP.contains(status) && (status < 500 || namedError);
        return refused ? new SupplierAnswer.Refused(message)
                : new SupplierAnswer.Unknown("HTTP " + status + (message == null ? "" : ": " + message));
    }

    private static boolean neverSent(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException
                    || t instanceof SocketTimeoutException && String.valueOf(t.getMessage()).toLowerCase(Locale.ROOT)
                            .contains("connect timed out")) {
                return true;
            }
        }
        return false;
    }
}

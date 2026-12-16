package com.odeysys.common.bookingdetails.client;

import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.flight.model.SupplierAccount;

import java.util.List;

/**
 * The service that quotes and executes a supplier's refunds. {@link #refund} is sent once: callers record an unknown
 * answer instead of repeating it.
 */
public interface AfterSalesClient {

    /**
     * Read timeout of a call that cancels tickets. Long, because giving up early leaves an unknown outcome, but below
     * the 5 minutes of the booking's lock.
     */
    int ACTION_TIMEOUT_MS = 240_000;

    boolean refunds(String supplierName);

    QuoteAnswer quote(SupplierAccount account, RefundBooking booking, List<Integer> passengerNos,
                      String correlationId);

    /** @param refundToken of the quote */
    SupplierAnswer refund(SupplierAccount account, RefundBooking booking, String refundToken, String correlationId);
}

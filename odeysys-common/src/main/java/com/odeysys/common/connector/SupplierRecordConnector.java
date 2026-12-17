package com.odeysys.common.connector;

import com.odeysys.common.bookingdetails.client.SupplierAnswer;
import com.odeysys.common.bookingdetails.dto.TimeLimitResponse;
import com.odeysys.common.flight.model.SupplierAccount;

import java.util.Optional;

/** The supplier's own record of a booked PNR: its time limits and its release (cancellation) after a void. */
public interface SupplierRecordConnector extends SupplierConnector {

    /** @return the time limits, empty when the supplier did not answer with the record */
    Optional<TimeLimitResponse> timeLimit(SupplierAccount account, String supplierPnr);

    /**
     * Cancels the record. Sent once, never retried.
     *
     * @param recordLocator {@code TT_TS_FB_SEGMENT_DETAIL.UNIVERSAL_RECORD_LOCATOR} of the booking, null when it has
     *                      none
     * @return {@link SupplierAnswer.Voided} when released, {@link SupplierAnswer.Refused} (message may be null) when
     * not, {@link SupplierAnswer.Unknown} when the outcome is not known
     */
    SupplierAnswer release(SupplierAccount account, String supplierPnr, String recordLocator);
}

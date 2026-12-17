package com.odeysys.common.bookingpayment.client;

import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.flight.model.TicketOutcome;

/**
 * What a confirmed bank payment pays for. Each flow (book and pay, pay after hold, import PNR, transfer PNR, reissue)
 * registers one bean; the confirmation finds it by {@link PendingBankPayment#flow()}.
 */
public interface BankTicketing {

    String flow();

    /** Calls the supplier once with what the flow stored in {@link PendingBankPayment#payload()}. */
    TicketOutcome issue(PendingBankPayment pending);
}

package com.odeysys.common.bookingpayment.model;

/** {@code TT_TS_TRANSACTION.CURRENT_PAYMENT_STATUS} and {@code PG_PAYMENT_STATUS} codes, as legacy. */
public final class TransactionStatus {

    /** Saved, nothing charged. */
    public static final int INITIATED = 4;
    public static final int PAID = 5;
    public static final int FAILED = 6;
    /** The bank holds (or may hold) the money and it was neither captured nor released; also an unknown outcome. */
    public static final int AUTHORIZED = 8;
    /** The bank hold was released. */
    public static final int RELEASED = 10;

    /** Legacy {@code PgPaymentStatus}: how far a bank payment got, only ever raised. */
    public static final int BANK_INITIAL = 1;
    public static final int BANK_SESSION_RETURNED = 2;
    public static final int BANK_CONFIRM_REACHED = 3;

    private TransactionStatus() {
    }
}

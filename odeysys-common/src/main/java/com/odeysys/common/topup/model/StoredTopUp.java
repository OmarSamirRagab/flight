package com.odeysys.common.topup.model;

/** A started top-up as stored, with its transaction's gateway, payment status and gateway session. */
public record StoredTopUp(TopUp topUp, int gatewayId, int paymentStatus, String sessionId, String successIndicator,
                          int userId) {
}

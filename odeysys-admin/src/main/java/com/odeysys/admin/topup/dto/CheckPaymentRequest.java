package com.odeysys.admin.topup.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * The frontend also sends the organization and the user who made the top-up; both are read from the stored payment.
 *
 * @param topUpRefNumber     reference of the top-up
 * @param paymentGatewayEnum number or name of legacy {@code PaymentGatewayEnum}; only Fawry can be asked
 */
public record CheckPaymentRequest(@NotBlank String topUpRefNumber,
                                  @Pattern(regexp = "0|FAWRY", message = "Only Fawry payments can be checked")
                                  String paymentGatewayEnum) {
}

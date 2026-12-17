package com.odeysys.admin.topup.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * A top-up an admin enters for an agency, or for the branch itself when {@code agencyId} is empty.
 *
 * @param branchId      group id of the branch
 * @param agencyId      code of the agency, e.g. AGN20
 * @param docId         uuid of the uploaded receipt
 * @param receiptNumber the frontend makes it up, like {@code Admin-12345}
 * @param paymentType   code of a {@code TopUpPaymentType}
 */
public record AddTopUpRequest(@NotNull Long branchId, String agencyId, @NotNull Double amount, @NotBlank String docId,
                              @NotBlank @Size(max = 20) String receiptNumber, String remarks, @NotNull Integer paymentType) {
}

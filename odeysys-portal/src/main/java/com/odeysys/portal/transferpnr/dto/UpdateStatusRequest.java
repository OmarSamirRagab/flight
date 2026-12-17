package com.odeysys.portal.transferpnr.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

/** Legacy {@code UpdateTransferPnrRequestPortalDto}; the status by name or by number, as legacy's enum. */
public record UpdateStatusRequest(
        @NotEmpty
        @Pattern(regexp = PnrRequest.PNR, message = "Pnr should be alphanumeric with minimum 6 and maximum 10 characters")
        String pnr,
        Status status) {

    /** Legacy {@code TransferPnrRequestStatus}, in its order ({@code TRANSFER_PNR_REQUEST_STATUS}). */
    public enum Status { PENDING, ACCEPTED, REJECTED, CANCELLED }
}

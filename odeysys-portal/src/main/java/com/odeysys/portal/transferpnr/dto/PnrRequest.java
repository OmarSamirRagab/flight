package com.odeysys.portal.transferpnr.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

/** Legacy {@code PnrRequestDto} / {@code ReceiveTransferRequestDto}. */
public record PnrRequest(
        @NotEmpty
        @Pattern(regexp = PnrRequest.PNR, message = "Pnr should be alphanumeric with minimum 6 and maximum 10 characters")
        String pnr) {

    public static final String PNR = "^[a-zA-Z0-9]{6,10}$";
}

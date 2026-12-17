package com.odeysys.portal.transferpnr.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

/** Legacy {@code TransferPnrRequestDto}; {@code toAgency} is upper-cased as its setter did. */
public record SendTransferRequest(
        @NotEmpty
        @Pattern(regexp = PnrRequest.PNR,
                message = "Pnr should be alphanumeric with minimum 6 and maximum 10 characters.")
        String pnr,
        @NotEmpty
        @Pattern(regexp = "^AGN\\d{1,7}$", message = SendTransferRequest.AGENCY_MESSAGE)
        String fromAgency,
        @NotEmpty
        @Pattern(regexp = "(?i)^AGN\\d{1,7}$", message = SendTransferRequest.AGENCY_MESSAGE)
        String toAgency) {

    static final String AGENCY_MESSAGE = "The agency code should start with \"AGN\" followed by 1 to 7 numbers.";

    public SendTransferRequest {
        toAgency = toAgency == null ? null : toAgency.toUpperCase();
    }
}

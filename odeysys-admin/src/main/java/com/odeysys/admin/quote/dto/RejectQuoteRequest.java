package com.odeysys.admin.quote.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * @param remarks number of the reason in the page's list
 * @param status  2, rejected: the only status the page can give
 */
public record RejectQuoteRequest(@NotNull @Min(1) @Max(6) Integer remarks, @NotNull @Min(2) @Max(2) Integer status) {
}

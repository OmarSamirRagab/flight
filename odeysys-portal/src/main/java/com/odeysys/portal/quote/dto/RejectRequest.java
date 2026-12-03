package com.odeysys.portal.quote.dto;

import jakarta.validation.constraints.NotNull;

public record RejectRequest(@NotNull Integer remarks, @NotNull Integer status) {
}

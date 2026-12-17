package com.odeysys.admin.agency.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * @param code           organization id of the agency
 * @param approvalStatus 1 approve, 2 reject
 */
public record AgencyApprovalRequest(@NotBlank String code, @NotNull @Min(1) @Max(2) Integer approvalStatus,
                                    String remarks) {
}

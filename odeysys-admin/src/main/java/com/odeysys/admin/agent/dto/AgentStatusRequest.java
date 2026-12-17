package com.odeysys.admin.agent.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** 1 activates, 0 deactivates. */
public record AgentStatusRequest(@NotNull @Min(0) @Max(1) Integer status) {
}

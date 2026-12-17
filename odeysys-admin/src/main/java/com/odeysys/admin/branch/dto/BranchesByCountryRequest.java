package com.odeysys.admin.branch.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;

/** Operating countries (group ids) whose branches are wanted. */
public record BranchesByCountryRequest(@NotNull List<@NotNull Integer> operatingCountryIds) {
}

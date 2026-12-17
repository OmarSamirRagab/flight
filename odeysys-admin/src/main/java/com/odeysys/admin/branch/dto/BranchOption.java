package com.odeysys.admin.branch.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** A branch of the branch drop-down (legacy {@code BranchDTO}); {@code code} is the organization id. */
@JsonPropertyOrder({"name", "code", "id"})
public record BranchOption(String name, String code, int id) {
}

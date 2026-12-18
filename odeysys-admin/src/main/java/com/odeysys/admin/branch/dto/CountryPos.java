package com.odeysys.admin.branch.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.admin.common.dto.IdName;

import java.util.List;

/** A country with its branches (legacy {@code BranchesCountryDTO}). */
public record CountryPos(String name, int id, @JsonInclude(JsonInclude.Include.NON_NULL) String code, List<IdName> branches) {
}

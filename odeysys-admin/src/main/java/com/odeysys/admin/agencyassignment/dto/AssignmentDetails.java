package com.odeysys.admin.agencyassignment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.odeysys.admin.common.dto.IdName;

import java.util.List;

/** One assignment; the lists are null unless asked for. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"categoryId", "attributeId", "agencyIds", "branchIds", "countryIds"})
public record AssignmentDetails(int categoryId, int attributeId, List<IdName> agencyIds, List<IdName> branchIds,
                                List<IdName> countryIds) {
}

package com.odeysys.admin.agencyassignment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One assigned attribute in the list. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"assignmentId", "status", "categoryName", "attributeName"})
public record AssignmentRow(int assignmentId, int status, String categoryName, String attributeName) {
}

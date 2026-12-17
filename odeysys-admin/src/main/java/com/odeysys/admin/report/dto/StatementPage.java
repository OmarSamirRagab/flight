package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code SearchStatementPaginatedResponse}: the page plus when the statement table was last rebuilt. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"payload", "total", "lastModTime"})
public record StatementPage(List<StatementRow> payload, long total, String lastModTime) {
}

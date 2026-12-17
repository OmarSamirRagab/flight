package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code CustomPaginatedResponse}: the page, the number of rows and the sales of all of them. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"payload", "total", "totalAmount"})
public record SalesPage(List<SalesRow> payload, long total, Double totalAmount) {
}

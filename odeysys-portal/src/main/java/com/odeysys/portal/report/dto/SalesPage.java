package com.odeysys.portal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code CustomPaginatedResponse}: the page plus the sum of its sales amounts. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"payload", "total", "totalAmount"})
public record SalesPage(List<SalesReportRow> payload, long total, Double totalAmount) {
}

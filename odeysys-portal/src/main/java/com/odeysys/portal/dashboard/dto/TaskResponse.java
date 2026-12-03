package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Legacy {@code TaskListResponse}: dates are strings in {@code java.sql.Timestamp#toString()} form
 * ({@code 2026-12-05 00:00:00.0}); {@code date} is null when there is no due date.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "date", "creationTime", "task"})
public record TaskResponse(Integer id, String date, String creationTime, String task) {
}

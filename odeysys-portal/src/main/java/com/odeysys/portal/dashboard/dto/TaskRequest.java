package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;

/** Legacy {@code TaskListRequest}; {@code creationTime} is accepted but no longer trusted. */
public record TaskRequest(Integer id,
                          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd") LocalDate date,
                          @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd") LocalDate creationTime,
                          String task) {
}

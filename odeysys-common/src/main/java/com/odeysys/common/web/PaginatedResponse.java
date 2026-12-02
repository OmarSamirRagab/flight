package com.odeysys.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/** Legacy {@code PaginatedResponse}: {@code {"payload":[...],"total":n}} (a null payload is written as null). */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"payload", "total"})
public record PaginatedResponse<T>(List<T> payload, long total) {
}

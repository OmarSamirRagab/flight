package com.odeysys.admin.common.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One entry of a drop-down. */
@JsonPropertyOrder({"id", "name"})
public record IdName(int id, String name) {
}

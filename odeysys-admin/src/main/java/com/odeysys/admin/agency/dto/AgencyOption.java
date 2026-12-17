package com.odeysys.admin.agency.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One agency of a drop-down; {@code id} is its group and {@code code} its organization id. */
@JsonPropertyOrder({"id", "name", "code"})
public record AgencyOption(Integer id, String name, String code) {
}

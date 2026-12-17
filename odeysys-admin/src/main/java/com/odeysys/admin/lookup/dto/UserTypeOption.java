package com.odeysys.admin.lookup.dto;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** A user type of the staff form. */
@JsonPropertyOrder({"id", "value"})
public record UserTypeOption(int id, String value) {
}

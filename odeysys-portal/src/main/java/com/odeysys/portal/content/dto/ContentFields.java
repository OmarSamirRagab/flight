package com.odeysys.portal.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code CMSContentField} (NON_NULL). */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"label", "title", "description"})
public record ContentFields(String label, String title, String description) {
}

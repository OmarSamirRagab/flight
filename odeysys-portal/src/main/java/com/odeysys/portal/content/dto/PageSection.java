package com.odeysys.portal.content.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import tools.jackson.databind.JsonNode;

/** Legacy {@code PageSectionRes} (NON_NULL); {@code sectionItems} is the stored JSON embedded as is. */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"sectionId", "contentFields", "backgroundImage", "sectionItems", "sectionOrder"})
public record PageSection(Integer sectionId, ContentFields contentFields, String backgroundImage,
                          JsonNode sectionItems, Integer sectionOrder) {
}

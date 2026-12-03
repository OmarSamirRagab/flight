package com.odeysys.portal.dashboard.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** Legacy {@code KnowledgeBasePortalDto}; {@code viewStatus}: 0 new, 1 updated since viewed, 2 viewed. */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "label", "url", "description", "viewStatus"})
public record KnowledgeBaseItem(Integer id, String label, String url, String description, int viewStatus) {
}

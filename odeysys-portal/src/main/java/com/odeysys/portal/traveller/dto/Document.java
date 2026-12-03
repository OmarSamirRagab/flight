package com.odeysys.portal.traveller.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"documentType", "document", "docExpiry", "issueCountry"})
public record Document(String documentType, String document, String docExpiry, String issueCountry) {
}

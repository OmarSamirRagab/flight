package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A category with the attributes an agency has in it (legacy {@code AgencyCategoryAssigmentDTO}).
 *
 * @param valueForExcel the attribute names joined with "- ", as legacy's spreadsheet column (legacy's JSON has it too)
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"valueForExcel", "CATEGORY_ID", "CATEGORY_NAME", "ASSIGNED_ATTRIBUTES"})
public record AgencyCategory(String valueForExcel, @JsonProperty("CATEGORY_ID") Integer categoryId,
                             @JsonProperty("CATEGORY_NAME") String categoryName,
                             @JsonProperty("ASSIGNED_ATTRIBUTES") List<Attribute> attributes) {

    public static AgencyCategory of(Integer categoryId, String categoryName, List<Attribute> attributes) {
        String excel = attributes.stream().map(attribute -> String.valueOf(attribute.attributeName()))
                .collect(Collectors.joining("- "));
        return new AgencyCategory(excel, categoryId, categoryName, attributes);
    }

    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"CATEGORY_ATTRIBUTE_ID", "ATTRIBUTE_NAME"})
    public record Attribute(@JsonProperty("CATEGORY_ATTRIBUTE_ID") Integer attributeId,
                            @JsonProperty("ATTRIBUTE_NAME") String attributeName) {
    }
}

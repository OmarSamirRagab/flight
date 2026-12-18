package com.odeysys.admin.orgcategory.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * A category of agencies with its attributes ({@code options}), as it is sent and answered. The id of the path counts, not
 * the one of the body. {@code haveDefaultValue} and {@code canEdit} may be left out.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"id", "name", "mandatory", "multiselect", "haveDefaultValue", "options", "status", "canEdit"})
public record OrgCategory(Integer id,
                          @NotBlank(message = "Name must not be empty or null") @Size(max = 255) String name,
                          @NotNull Boolean mandatory,
                          @NotNull Boolean multiselect,
                          Boolean haveDefaultValue,
                          @NotNull(message = "Options list must not be null") List<@NotNull @Valid Option> options,
                          @NotNull(message = "status must not be null") Boolean status,
                          Boolean canEdit) {

    /** An attribute; a new one has no id or 0. {@code isDefault} may be left out. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "name", "status", "isDefault"})
    public record Option(Integer id,
                         @NotBlank(message = "Option name must not be empty or null") @Size(max = 255) String name,
                         @NotNull Boolean status,
                         Boolean isDefault) {

        @JsonIgnore
        public boolean isNew() {
            return id == null || id == 0;
        }
    }

    public OrgCategory withOptions(List<Option> options) {
        return new OrgCategory(id, name, mandatory, multiselect, haveDefaultValue, options, status, canEdit);
    }
}

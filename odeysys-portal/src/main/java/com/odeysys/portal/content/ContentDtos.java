package com.odeysys.portal.content;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import jakarta.validation.constraints.NotEmpty;
import tools.jackson.databind.JsonNode;

/** Response and request shapes of the CMS and advertisement endpoints, identical to the legacy DTOs. */
public final class ContentDtos {

    private ContentDtos() {
    }

    /** Legacy {@code PromotionDto}. */
    public record PromotionDto(String url) {
    }

    /** Legacy {@code TextSliderDto}. */
    public record TextSliderDto(String content) {
    }

    /** Legacy {@code CMSContentField} (NON_NULL). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"label", "title", "description"})
    public record ContentFields(String label, String title, String description) {
    }

    /** Legacy {@code PageSectionRes} (NON_NULL); {@code sectionItems} is the stored JSON embedded as is. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"sectionId", "contentFields", "backgroundImage", "sectionItems", "sectionOrder"})
    public record PageSection(Integer sectionId, ContentFields contentFields, String backgroundImage,
                              JsonNode sectionItems, Integer sectionOrder) {
    }

    /** Legacy {@code CMSFeedbackEmailDTO}. */
    public record FeedbackRequest(
            @NotEmpty(message = "Email Address is required.") String email,
            @NotEmpty(message = "Subject is required.") String subject,
            @NotEmpty(message = "Message is required.") String message,
            @NotEmpty(message = "Full name is required.") String name) {
    }

    /**
     * Legacy {@code com.tt.nc.v2.model.ResponseMessageDto} (NON_NULL). Legacy wrote {@code statusText} from Spring 4's
     * {@code HttpStatus.toString()}, which is just "200".
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonPropertyOrder({"status", "statusText", "message"})
    public record StatusMessage(Integer status, String statusText, String message) {
    }
}

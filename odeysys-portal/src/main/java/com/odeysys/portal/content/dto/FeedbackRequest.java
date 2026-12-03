package com.odeysys.portal.content.dto;

import jakarta.validation.constraints.NotEmpty;

/** Legacy {@code CMSFeedbackEmailDTO}. */
public record FeedbackRequest(
        @NotEmpty(message = "Email Address is required.") String email,
        @NotEmpty(message = "Subject is required.") String subject,
        @NotEmpty(message = "Message is required.") String message,
        @NotEmpty(message = "Full name is required.") String name) {
}

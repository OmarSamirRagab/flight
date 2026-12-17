package com.odeysys.common.messaging.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Client of the NDC Messaging service (port of legacy {@code NdcMessagingRepositoryImpl}). Request bodies reproduce
 * what legacy Jackson 2 produced from its Lombok DTOs, including properties written under two names
 * ({@code isUseStandardMessage}/{@code useStandardMessage}, {@code isBodyHtml}/{@code bodyHtml}): the receiving
 * service is not ours, so both spellings are sent and it keeps reading the one it reads today.
 */
@Slf4j
@Component
public class NdcMessagingClient {

    private final RestClient restClient;
    private final NdcMessagingProperties properties;
    private final JsonMapper jsonMapper;

    public NdcMessagingClient(NdcMessagingProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        // Built here: Spring Boot 4 only auto-configures RestClient.Builder with spring-boot-starter-restclient.
        // Timeouts so a hung messaging service cannot hold a login request forever (legacy had none).
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        requestFactory.setReadTimeout(Duration.ofSeconds(30));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .defaultHeader("Client-Id", properties.clientId())
                .defaultHeader("accept", properties.accept())
                .defaultHeader("x-api-key", properties.apiKey())
                .build();
    }

    /** Single message (OTP), legacy {@code NdcMessagingRequest}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Request(
            int channel,
            String receiver,
            String message,
            @JsonProperty("isUseStandardMessage") boolean isUseStandardMessage,
            EmailRequest emailRequest,
            @JsonProperty("useStandardMessage") boolean useStandardMessage,
            @JsonProperty("failure") boolean failure) {

        public static Request sms(int channel, String receiver, String message) {
            return new Request(channel, receiver, message, true, null, true, false);
        }

        public static Request email(int channel, String receiver, String message, String subject) {
            return new Request(channel, receiver, message, false,
                    new EmailRequest(subject, null, false, null), false, false);
        }
    }

    public record EmailRequest(String subject, @JsonProperty("ccs") List<String> ccs,
                               @JsonProperty("bodyHtml") boolean bodyHtml, List<Object> attachmentFiles) {
    }

    /** E-mail to a list of recipients, legacy {@code NDCMessagingRequestRecipients}. */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record MailRequest(
            String subject,
            String body,
            @JsonProperty("isBodyHtml") boolean isBodyHtml,
            @JsonProperty("bodyHtml") boolean bodyHtml,
            List<Object> attachmentFiles,
            List<String> recipients,
            @JsonProperty("ccs") List<String> ccs) {

        public static MailRequest html(String subject, String body, List<String> recipients, List<String> ccs) {
            return html(subject, body, recipients, ccs, List.of());
        }

        public static MailRequest html(String subject, String body, List<String> recipients, List<String> ccs,
                                       List<Attachment> attachments) {
            return new MailRequest(subject, body, true, true, attachments.stream().<Object>map(file ->
                    new AttachmentFile(Base64.getEncoder().encodeToString(file.content()), file.name())).toList(),
                    recipients, ccs);
        }
    }

    /** A file sent with a mail. */
    public record Attachment(String name, byte[] content) {
    }

    /** Legacy {@code NDCMessagingRequestRecipients.AttachmentFile}; the service spells it this way. */
    record AttachmentFile(String attachmentBase64, String attachmentNameWithExstention) {
    }

    /** Outcome of a send: {@code errorMessage} is null on success. */
    public record Result(boolean sent, String errorMessage) {
    }

    public Result send(Request request) {
        return post(properties.url(), request);
    }

    public Result sendMail(MailRequest request) {
        return post(properties.recipientsUrl(), request);
    }

    private Result post(String url, Object body) {
        try {
            Map<?, ?> success = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            // Legacy counts a send as successful only when the service returned a body.
            return success != null ? new Result(true, null) : new Result(false, "Received empty response.");
        } catch (RestClientResponseException e) {
            String responseBody = e.getResponseBodyAsString();
            return new Result(false, responseBody.isBlank() ? "Received empty error response." : errorMessageOf(responseBody));
        } catch (RestClientException e) {
            log.error("[NdcMessagingClient][post] messaging service unreachable", e);
            return new Result(false, e.getMessage());
        }
    }

    private String errorMessageOf(String body) {
        try {
            Map<?, ?> error = jsonMapper.readValue(body, Map.class);
            Object message = error.get("ErrorMessage");
            return message == null ? null : message.toString();
        } catch (RuntimeException e) {
            return "Failed to parse error response: " + e.getMessage();
        }
    }
}

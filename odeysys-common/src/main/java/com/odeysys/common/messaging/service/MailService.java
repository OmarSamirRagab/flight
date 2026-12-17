package com.odeysys.common.messaging.service;

import com.odeysys.common.messaging.client.NdcMessagingClient;
import com.odeysys.common.messaging.repository.MailNotificationRepository;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * System e-mails (port of legacy {@code EmailSenderServiceImpl} + {@code TT_TS_EMAIL_NOTIFICATION} bookkeeping).
 * Mail goes through NDC Messaging; there is no SMTP. Each mail can be recorded in {@code TT_TS_EMAIL_NOTIFICATION}
 * like legacy (status 0 = queued, 1 = sent, 2 = failed).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    public static final int STATUS_QUEUED = 0;
    public static final int STATUS_SENT = 1;
    public static final int STATUS_FAILED = 2;

    private final NdcMessagingClient messaging;
    private final MailNotificationRepository notifications;

    /** A classpath HTML template with legacy {@code xxxName}-style placeholders replaced verbatim. */
    public String render(String classpathTemplate, Map<String, String> placeholders) {
        String html;
        try {
            html = new ClassPathResource(classpathTemplate).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing mail template " + classpathTemplate, e);
        }
        for (Map.Entry<String, String> placeholder : placeholders.entrySet()) {
            html = html.replace(placeholder.getKey(), placeholder.getValue() == null ? "null" : placeholder.getValue());
        }
        return html;
    }

    /** Sends an HTML mail now; never throws (legacy treated any failure as "not sent"). */
    public boolean sendHtml(String subject, String body, List<String> recipients) {
        return sendHtml(subject, body, recipients, List.of());
    }

    /** Same, with CC addresses (blank ones are dropped). */
    public boolean sendHtml(String subject, String body, List<String> recipients, List<String> ccs) {
        return sendHtml(subject, body, recipients, ccs, List.of());
    }

    /** Same, with attached files. */
    public boolean sendHtml(String subject, String body, List<String> recipients, List<String> ccs,
                            List<NdcMessagingClient.Attachment> attachments) {
        if (subject == null || subject.isBlank() || body == null || body.isBlank() || recipients.isEmpty()
                || recipients.stream().anyMatch(r -> r == null || r.isBlank())) {
            return false;
        }
        try {
            NdcMessagingClient.Result result = messaging.sendMail(NdcMessagingClient.MailRequest.html(subject, body, recipients,
                    ccs.stream().filter(cc -> cc != null && !cc.isBlank()).toList(), attachments));
            if (!result.sent()) {
                log.error("[MailService][sendHtml] not sent: {}", result.errorMessage());
            }
            return result.sent();
        } catch (RuntimeException e) {
            log.error("[MailService][sendHtml] not sent", e);
            return false;
        }
    }

    public record Notification(String subject, String to, String from, String text, int status, String organizationId,
                               int operationType) {
    }

    /** Inserts a {@code TT_TS_EMAIL_NOTIFICATION} row and returns its id. */
    public long record(Notification notification) {
        return notifications.insert(notification.subject(), notification.to(), notification.from(), notification.text(),
                notification.status(), notification.organizationId(), notification.operationType());
    }

    public void markSent(long notificationId, boolean sent) {
        notifications.updateStatus(notificationId, sent ? STATUS_SENT : STATUS_FAILED);
    }
}

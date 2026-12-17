package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyOption;
import com.odeysys.admin.agency.model.AgencyForm;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository.Contact;
import com.odeysys.admin.agency.repository.AgencyApprovalRepository.Owner;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.common.messaging.service.MailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** E-mails to the owner of an agency, with the legacy texts. A failure is logged, never thrown. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgencyMailer {

    static final String APPROVED_SUBJECT = "User Credentials Activation";

    static final String CREATED_SUBJECT = "New User Creation for Odeysys Travel Portal";
    static final String CREDENTIALS_SUBJECT = "User Credentials for Portal Login";
    static final String MASKED_PASSWORD = "********";

    private static final String CREATED_TEMPLATE = "mail/accountRegistration.html";
    private static final int EMAIL_OPERATION_AGENCY_CREATED = 0;
    private static final String REJECTED_TEMPLATE = "mail/accountRejection.html";
    /** Legacy {@code project.name}. */
    private static final String PROJECT = "Wonder Travel";

    private final MailService mail;
    private final AdminProperties properties;
    private final AgencyApprovalRepository approvals;

    /** Two mails: the agency waits for approval, and the login that will work then. */
    public void sendCreated(AgencyForm.Contact owner, AgencyOption agency, String password) {
        try {
            Map<String, String> values = values(owner.name(), "User Name:", agency);
            values.put("xxxAccountType", "User");
            String body = mail.render(CREATED_TEMPLATE, values);
            boolean sent = mail.sendHtml(CREATED_SUBJECT, body, List.of(owner.email()),
                    Collections.singletonList(properties.mail().adminContactEmail()));
            record(CREATED_SUBJECT, body, sent, owner, agency);

            sent = mail.sendHtml(CREDENTIALS_SUBJECT, credentials(owner, agency, password), List.of(owner.email()));
            record(CREDENTIALS_SUBJECT, credentials(owner, agency, MASKED_PASSWORD), sent, owner, agency);
        } catch (RuntimeException e) {
            log.error("[AgencyMailer][sendCreated] not sent", e);
        }
    }

    private static String credentials(AgencyForm.Contact owner, AgencyOption agency, String password) {
        return "<html><body> Dear " + escape(owner.name()) + ",<br/> Your User has been created successfully.<br/>"
                + "Please Note: your Login Credentials will be activated after approving your agency.<br/><br/>"
                + "<h2>Login Credentials</h2><table><tr><td>User Code : </td><td>" + escape(agency.code())
                + "</td></tr><tr><td>User : </td><td>" + escape(owner.email())
                + "</td></tr><tr><td>Password : </td><td>" + escape(password)
                + "</td></tr></table><br/>Thanks,<br/><br/>" + PROJECT + "</body></html>";
    }

    private void record(String subject, String body, boolean sent, AgencyForm.Contact owner, AgencyOption agency) {
        mail.record(new MailService.Notification(subject, owner.email(), properties.mail().fromAddress(), body,
                sent ? MailService.STATUS_SENT : MailService.STATUS_FAILED, agency.code(), EMAIL_OPERATION_AGENCY_CREATED));
    }

    public void sendApproved(Owner owner) {
        String body = "<html><body> Dear " + escape(owner.name()) + ",<br/> Your User has been Approved successfully.<br/>"
                + "Your Login Credential are same that are given in previous mail and activated successfully.<br/><br/>"
                + "Thanks,<br/>" + PROJECT + "</body></html>";
        mail.sendHtml(APPROVED_SUBJECT, body, Collections.singletonList(owner.email()));
    }

    /** Shows the contact of the agency's branch, or ours when it has none; we get a copy. */
    public void sendRejected(Owner owner, AgencyOption agency) {
        try {
            String subject = "Agency " + agency.name() + " Rejected from " + PROJECT + " Portal";
            mail.sendHtml(subject, mail.render(REJECTED_TEMPLATE, values(owner.name(), "Agency Name:", agency)),
                    Collections.singletonList(owner.email()), Collections.singletonList(properties.mail().adminContactEmail()));
        } catch (RuntimeException e) {
            log.error("[AgencyMailer][sendRejected] not sent", e);
        }
    }

    private Map<String, String> values(String ownerName, String label, AgencyOption agency) {
        AdminProperties.Mail ours = properties.mail();
        Contact contact = approvals.findBranchContact(agency.id())
                .orElseGet(() -> new Contact(ours.adminContactEmail(), ours.adminContactNo()));
        LocalDateTime now = LocalDateTime.now();
        String images = properties.frontendUrl() + "/static/images/";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxxCurrentYear", String.valueOf(now.getYear()));
        values.put("xxxDashboardLogoImg", images + "dashboard_logo.jpg");
        values.put("xxxShadowImg", images + "shadow.jpg");
        values.put("xximage01xx", images + "image_01.jpg");
        values.put("xxxMailImg", images + "mail.png");
        values.put("xxxPhoneImg", images + "phn.png");
        values.put("xxxHeaderContectNo", escape(contact.phone()));
        values.put("xxxHeaderContectEmail", escape(contact.email()));
        values.put("xxxContactPersonName", escape(ownerName));
        values.put("xxxAccountName", label + escape(agency.name()));
        return values;
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }
}

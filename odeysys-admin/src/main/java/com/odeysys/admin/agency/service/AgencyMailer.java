package com.odeysys.admin.agency.service;

import com.odeysys.admin.agency.dto.AgencyOption;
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
import java.util.Locale;
import java.util.Map;

/** E-mails to the owner of an agency, with the legacy texts. A failure is logged, never thrown. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgencyMailer {

    static final String APPROVED_SUBJECT = "User Credentials Activation";

    private static final String REJECTED_TEMPLATE = "mail/accountRejection.html";
    /** Legacy {@code project.name}. */
    private static final String PROJECT = "Wonder Travel";

    private final MailService mail;
    private final AdminProperties properties;
    private final AgencyApprovalRepository approvals;

    public void sendApproved(Owner owner) {
        String body = "<html><body> Dear " + escape(owner.name()) + ",<br/> Your User has been Approved successfully.<br/>"
                + "Your Login Credential are same that are given in previous mail and activated successfully.<br/><br/>"
                + "Thanks,<br/>" + PROJECT + "</body></html>";
        mail.sendHtml(APPROVED_SUBJECT, body, Collections.singletonList(owner.email()));
    }

    /** Shows the contact of the agency's branch, or ours when it has none; we get a copy. */
    public void sendRejected(Owner owner, AgencyOption agency) {
        try {
            AdminProperties.Mail ours = properties.mail();
            Contact contact = approvals.findBranchContact(agency.id())
                    .orElseGet(() -> new Contact(ours.adminContactEmail(), ours.adminContactNo()));
            String subject = "Agency " + agency.name() + " Rejected from " + PROJECT + " Portal";
            mail.sendHtml(subject, mail.render(REJECTED_TEMPLATE, rejection(owner, agency, contact)),
                    Collections.singletonList(owner.email()), Collections.singletonList(ours.adminContactEmail()));
        } catch (RuntimeException e) {
            log.error("[AgencyMailer][sendRejected] not sent", e);
        }
    }

    private Map<String, String> rejection(Owner owner, AgencyOption agency, Contact contact) {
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
        values.put("xxxContactPersonName", escape(owner.name()));
        values.put("xxxAccountName", "Agency Name:" + escape(agency.name()));
        return values;
    }

    private static String escape(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }
}

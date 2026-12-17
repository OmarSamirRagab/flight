package com.odeysys.admin.staff.service;

import com.odeysys.admin.config.AdminProperties;
import com.odeysys.admin.staff.model.StaffData;
import com.odeysys.common.messaging.service.MailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** E-mails to staff, with the legacy subjects. A failure is logged, never thrown. */
@Slf4j
@Component
@RequiredArgsConstructor
public class StaffMailer {

    static final String CREDENTIALS_SUBJECT = "Mid-office User Credential for NDC Admin";
    static final String APPROVED_SUBJECT = "User Credentials for Approve";
    static final String REJECTED_SUBJECT = "User Credentials for Reject";
    static final String MASKED_PASSWORD = "********";

    private static final String CREDENTIALS_TEMPLATE = "mail/userCredentialStaff.html";
    private static final int EMAIL_OPERATION_STAFF_CREATED = 4;
    /** Legacy {@code project.name}. */
    private static final String TEAM = "Wonder Travel";

    private final MailService mail;
    private final AdminProperties properties;

    /** The copy kept in TT_TS_EMAIL_NOTIFICATION has the password masked. */
    public void sendCredentials(StaffData staff, String password, String organizationId) {
        try {
            String body = mail.render(CREDENTIALS_TEMPLATE, credentials(staff, password));
            boolean sent = mail.sendHtml(CREDENTIALS_SUBJECT, body, List.of(staff.email()));
            mail.record(new MailService.Notification(CREDENTIALS_SUBJECT, staff.email(), properties.mail().fromAddress(),
                    mail.render(CREDENTIALS_TEMPLATE, credentials(staff, MASKED_PASSWORD)),
                    sent ? MailService.STATUS_SENT : MailService.STATUS_FAILED, organizationId,
                    EMAIL_OPERATION_STAFF_CREATED));
        } catch (RuntimeException e) {
            log.error("[StaffMailer][sendCredentials] not sent", e);
        }
    }

    private Map<String, String> credentials(StaffData staff, String password) {
        LocalDateTime now = LocalDateTime.now();
        String images = properties.frontendUrl() + "/static/images/";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxdatexx", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxdayxx", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxxCurrentYear", String.valueOf(now.getYear()));
        values.put("xxshadowImgxx", images + "shadow.jpg");
        values.put("xximage01xx", images + "image_01.jpg");
        values.put("xxloginBtnImgxx", images + "login_button_01.jpg");
        values.put("xxdashboarImgxx", images + "dashboard_logo.jpg");
        values.put("xxmessagexx", "Use above credential for Login in ODEYSYS Travel,&nbsp;");
        values.put("xxloginHrefxx", properties.frontendUrl());
        values.put("xxpasswordxx", HtmlUtils.htmlEscape(password));
        values.put("xxuserxx", HtmlUtils.htmlEscape(staff.userName().trim()));
        values.put("xxusernamexx", HtmlUtils.htmlEscape(staff.name()));
        return values;
    }

    public void sendDecision(String name, String email, boolean approved) {
        if (email == null || email.isBlank()) {
            return;
        }
        String outcome = approved
                ? "Your staff credential has been approved.<br/>Please note: your login credentials have been activated."
                : "Your staff credential has been rejected.<br/>Please note: your login credentials have been rejected.";
        String body = "<html><body> Dear " + HtmlUtils.htmlEscape(name == null ? "" : name) + ",<br/> " + outcome
                + "<br/><br/><table><tr><td>User : </td><td>" + HtmlUtils.htmlEscape(email)
                + "</td></tr></table><br/>Thanks,<br/><br/>" + TEAM + " Team</body></html>";
        mail.sendHtml(approved ? APPROVED_SUBJECT : REJECTED_SUBJECT, body, List.of(email));
    }
}

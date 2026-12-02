package com.odeysys.portal.registration;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.MailService;
import com.odeysys.portal.config.PortalProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Agency self-registration ({@code POST /v2/auth/registerAction}). Port of legacy
 * {@code LoginApplicationServiceImpl.registerAction} + {@code RegisterService}: the request is stored in
 * {@code TT_AGENCY_REGISTER} (status 0, approved later in admin), the sales team is notified through a queued
 * {@code TT_TS_EMAIL_NOTIFICATION} row (type 5) and the registrant gets a confirmation e-mail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RegistrationService {

    static final String INVALID_PHONE = "Invalid phone number format. Expected format: phoneCode-phoneNum";
    static final String DUPLICATE = "Same registration data already exists.";
    static final String FAILED = "Unable to receive registration request.";
    static final int EMAIL_OPERATION_REGISTRATION = 5;

    private final JdbcClient jdbc;
    private final MailService mail;
    private final PortalProperties properties;

    /** Legacy request body {@code RegisterRequestDto}. */
    public record RegisterRequest(String email, String name, String contactName, String phoneNo, String postalCode,
                                  String contactNo, String address1, String address2, String companyUrl,
                                  Integer countryId, Integer stateId, Integer cityId, Integer postOfficeBox,
                                  Integer faxNo) {
    }

    @Transactional
    public void register(RegisterRequest request) {
        String[] phone = splitPhone(request.phoneNo());
        String[] contact = splitPhone(request.contactNo());
        if (request.countryId() == null || request.stateId() == null || request.cityId() == null) {
            // Legacy failed with a NullPointerException (500); answered as a normal failure instead.
            throw LegacyApiException.badRequest(FAILED);
        }

        Integer duplicates = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_AGENCY_REGISTER
                        WHERE NAME = ? AND COMPANY_NAME = ? AND EMAIL = ? AND PHONE_CODE = ? AND CONTACT_NO = ?
                          AND STATUS NOT IN (3)""")
                .params(request.contactName(), request.name(), request.email(), contact[0], contact[1])
                .query(Integer.class).single();
        if (duplicates != null && duplicates > 0) {
            throw LegacyApiException.badRequest(DUPLICATE);
        }

        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_REGISTER
                            (COMPANY_NAME, NAME, EMAIL, PHONE_CODE_ONE, PHONE_NO_ONE, PHONE_CODE, CONTACT_NO,
                             COUNTRY_ID, STATE_ID, CITY_ID, PO_BOX, POSTAL_CODE, ADDRESS_ONE, ADDRESS_TWO, FAX_NO,
                             COMPNAY_URL, STATUS, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)""")
                .params(request.name(), request.contactName(), request.email(), phone[0], phone[1], contact[0],
                        contact[1], String.valueOf(request.countryId()), String.valueOf(request.stateId()),
                        String.valueOf(request.cityId()), request.postOfficeBox(), request.postalCode(),
                        request.address1(), request.address2(), request.faxNo(), request.companyUrl(), now, now)
                .update();

        queueSalesNotification(request, contact[1]);
        sendConfirmation(request);
    }

    /** Legacy {@code MapperUtil.processPhoneNumber}: "code-number"; a null value becomes two empty parts. */
    private static String[] splitPhone(String value) {
        if (value == null) {
            return new String[]{"", ""};
        }
        String[] parts = value.split("-");
        if (parts.length != 2) {
            throw LegacyApiException.badRequest(INVALID_PHONE);
        }
        return parts;
    }

    /** Queued (status 0) for the legacy mail job, exactly as legacy {@code prepareRegisterMail}. */
    private void queueSalesNotification(RegisterRequest request, String contactNumber) {
        LocalDateTime now = LocalDateTime.now();
        String assets = properties.assetBaseUrl() + "/static/images/";
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
        values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
        values.put("xxxName", request.contactName());
        values.put("xxxEmail", request.email());
        values.put("xxxCountry", "");
        values.put("xxxLanguage", "NA");
        values.put("xxxContact", contactNumber);
        values.put("xxxCurrentYear", String.valueOf(now.getYear()));
        values.put("xxxDashboardLogoImg", assets + "dashboard_logo.jpg");
        values.put("xxxLoginURL", properties.assetBaseUrl());
        values.put("xxxShadowImg", assets + "shadow.jpg");
        values.put("xximage01xx", assets + "image_01.jpg");
        values.put("xxxMailImg", assets + "mail.png");
        values.put("xxxPhoneImg", assets + "phn.png");
        long id = mail.record(new MailService.Notification("New Agency Registration for Odeysys Travel Portal",
                properties.mail().registrationNotifyTo(), properties.mail().fromAddress(),
                mail.render("mail/agencyRegistrationRequest.html", values), MailService.STATUS_QUEUED, null,
                EMAIL_OPERATION_REGISTRATION));
        if (id <= 0) {
            throw LegacyApiException.badRequest(FAILED);
        }
    }

    private static String esc(String value) {
        return value == null ? "null" : HtmlUtils.htmlEscape(value);
    }

    /** Best effort, like legacy: a failed confirmation does not fail the registration. */
    private void sendConfirmation(RegisterRequest request) {
        String body = "<html><body> Dear " + esc(request.contactName()) + ",<br/> Your user registration request successfully "
                + "received..<br/>Please Note: your user will be created after approving your user registration "
                + "request.<br/><br/><h2>User Registration Details</h2><table><tr><td>User Name : </td><td>"
                + esc(request.name()) + "</td></tr><tr><td>User Owner Name : </td><td>" + esc(request.contactName())
                + "</td></tr><tr><td>Contact Email : </td><td>" + esc(request.email())
                + "</td></tr></table><br/>Thanks,<br/><br/>Wonder Travel</body></html>";
        if (!mail.sendHtml("Registration For User Successfully", body, List.of(request.email() == null ? "" : request.email()))) {
            log.warn("[RegistrationService][sendConfirmation] confirmation not sent");
        }
    }
}

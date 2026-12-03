package com.odeysys.portal.setting.agent.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.common.web.PaginatedResponse;
import com.odeysys.portal.auth.model.AgentRoles;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.file.service.AttachmentStore;
import com.odeysys.portal.setting.agent.dto.AgentRequest;
import com.odeysys.portal.setting.agent.dto.AgentResponse;
import com.odeysys.portal.setting.agent.dto.AgentRow;
import com.odeysys.portal.setting.agent.dto.CreditLimit;
import com.odeysys.portal.setting.agent.repository.TravelAgentRepository;
import com.odeysys.portal.setting.agent.repository.TravelAgentRepository.Staff;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Agency staff management ({@code /v2/setting/travel_agent}). Port of legacy {@code TravelAgentAppServiceImpl},
 * {@code AgentPortalService} and the rest {@code AgentService}: same tables, validation messages and welcome e-mail.
 * Fixed against legacy: every call is limited to the caller's own agency (legacy let anyone change or move any
 * agency's staff), changes need an agency manager, the login name always uses the caller's agency code, the
 * duplicate e-mail check is parameterised and actually runs, and the stored copy of the welcome e-mail does not keep
 * the password.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TravelAgentService {

    static final String NOT_CREATED = "Agent not created.";
    static final int EMAIL_OPERATION_AGENT_CREATED = 4;
    private static final Pattern EMAIL = Pattern.compile("^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,4}$");
    private static final Pattern NAME = Pattern.compile("^[-_a-zA-Z]+(\\s+[-_a-zA-Z]+)*$");
    private static final Pattern DIGITS = Pattern.compile("^\\d+$");
    private static final DateTimeFormatter JOINING_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TravelAgentRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final AttachmentStore attachments;
    private final MailService mail;
    private final PortalProperties properties;

    // ---------------------------------------------------------------- list / read

    public PaginatedResponse<AgentRow> list(PortalSessionUser user, String name, String phone, String email,
                                            Integer page, Integer size) {
        int group = groupId(user);
        Long total = repository.countStaff(group, name, phone, email);
        List<AgentRow> rows = repository.findStaffPage(group, name, phone, email, page, size);
        return new PaginatedResponse<>(rows, total == null ? 0 : total);
    }

    public AgentResponse get(PortalSessionUser user, int id) {
        Staff staff = repository.findStaff(id, groupId(user))
                .orElseThrow(() -> new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED));

        List<String> phones = new ArrayList<>();
        if (notBlank(staff.phone())) {
            phones.add(staff.code() + "-" + staff.phone());
        }
        if (notBlank(staff.phone2())) {
            phones.add(staff.code2() + "-" + staff.phone2());
        }
        List<String> emails = new ArrayList<>();
        if (notBlank(staff.email())) {
            emails.add(staff.email());
        }
        if (notBlank(staff.email1())) {
            emails.add(staff.email1());
        }
        List<CreditLimit> limits = repository.findCreditLimits(id);
        List<String> docs = repository.findDocumentPaths(id);
        return new AgentResponse(blankToNull(staff.name()), phones, emails,
                staff.joined() == null ? null : staff.joined().format(JOINING_DATE),
                TravelAgentRepository.position(staff.position()),
                blankToNull(staff.address()),
                notBlank(staff.creditLimit()) ? new BigDecimal(staff.creditLimit().trim()) : null,
                limits, docs.isEmpty() ? null : docs);
    }

    /** {@code GET email-exists}: is the login name {@code <agency>:<email>} taken (by someone other than {@code id})? */
    public boolean emailExists(PortalSessionUser user, String email, Integer id) {
        return email != null && aliasTaken(user, email, id);
    }

    // ---------------------------------------------------------------- create / update / status

    @Transactional
    public void create(PortalSessionUser user, AgentRequest request) {
        AgentRoles.requireAgencyManager(user);
        Validated input = validate(user, request, null);
        String password = newPassword();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        Number key = repository.insertUser(alias(user, input.email()), passwordEncoder.encode(password),
                input.code() + "-" + input.phone(), input.phone2(), input.email(), input.name(), now);
        if (key == null) {
            throw LegacyApiException.conflict(NOT_CREATED);
        }
        int userId = key.intValue();
        repository.insertGroupMapping(userId, groupId(user));
        repository.insertStaff(userId, groupId(user), String.valueOf(input.position()), request.address(),
                Date.valueOf(input.joined()), input.email(), input.email1(), input.phone(), input.phone2(),
                input.code(), input.code2(), input.creditLimit());
        saveCreditLimits(userId, request.agentCreditLimitList());
        saveDocuments(user, userId, request.docIds());
        sendWelcomeMail(user, input, password);
    }

    @Transactional
    public void update(PortalSessionUser user, int id, AgentRequest request) {
        AgentRoles.requireAgencyManager(user);
        requireOwnStaff(user, id);
        Validated input = validate(user, request, id);
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        // The login name (USER_ALIAS) stays as it was, like legacy.
        repository.updateUser(input.code() + "-" + input.phone(), input.phone2(), input.email(), input.name(), now,
                id);
        repository.updateStaff(String.valueOf(input.position()), request.address(), Date.valueOf(input.joined()),
                input.email(), input.email1(), input.phone(), input.phone2(), input.code(), input.code2(),
                input.creditLimit(), id, groupId(user));
        repository.deleteCreditLimits(id);
        saveCreditLimits(id, request.agentCreditLimitList());
        repository.deleteDocuments(id);
        saveDocuments(user, id, request.docIds());
    }

    /** Sets (or, without a status, toggles) the agent's status; it is also the user's login status. */
    @Transactional
    public void changeStatus(PortalSessionUser user, int id, Integer status) {
        AgentRoles.requireAgencyManager(user);
        int current = requireOwnStaff(user, id);
        int newStatus = status != null ? status : (current == 1 ? 0 : 1);
        repository.updateStaffStatus(newStatus, id, groupId(user));
        repository.updateUserStatus(newStatus, Timestamp.valueOf(LocalDateTime.now()), id);
    }

    /** The staff member's status, or 401 when the id is not staff of the caller's agency. */
    private int requireOwnStaff(PortalSessionUser user, int id) {
        return repository.findStaffStatus(id, groupId(user))
                .orElseThrow(() -> new LegacyErrorModelException(401, AgentRoles.ACCESS_DENIED));
    }

    private void saveCreditLimits(int userId, List<CreditLimit> limits) {
        if (limits == null) {
            return;
        }
        int sequence = 0;
        for (CreditLimit limit : limits) {
            if (limit == null || limit.amount() == null) {
                continue;
            }
            repository.insertCreditLimit(userId, sequence++,
                    limit.month() == null ? null : String.valueOf(limit.month()), limit.year(),
                    new BigDecimal(limit.amount()));
        }
    }

    private void saveDocuments(PortalSessionUser user, int userId, List<String> docIds) {
        if (docIds == null) {
            return;
        }
        int sequence = 1;
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        for (String docId : docIds) {
            if (docId == null || docId.isBlank()) {
                continue;
            }
            String path = attachments.store(docId, "agent", String.valueOf(userId));
            repository.insertDocument(userId, sequence++, path.substring(path.lastIndexOf('/') + 1), path,
                    user.getUserId(), now);
        }
    }

    // ---------------------------------------------------------------- validation (legacy validateGenericFieldAgentForm)

    private record Validated(String name, String email, String email1, String code, String phone, String code2,
                             String phone2, LocalDate joined, int position, String creditLimit) {
    }

    private Validated validate(PortalSessionUser user, AgentRequest request, Integer existingId) {
        StringBuilder errors = new StringBuilder();
        List<String> emails = request.emails() == null ? List.of() : request.emails();
        List<String> phones = request.phones() == null ? List.of() : request.phones();
        String email = emails.isEmpty() ? null : trim(emails.get(0));
        String email1 = emails.size() > 1 ? trim(emails.get(1)) : null;
        String name = trim(request.name());

        boolean mandatoryMissing = !notBlank(name) || !notBlank(email) || phones.isEmpty()
                || request.dateJoining() == null || request.position() == null;
        if (notBlank(email)) {
            if (!EMAIL.matcher(email).matches()) {
                errors.append("Please fill valid  email id,");
            }
            if (email.length() > 50) {
                errors.append("Maximum 50 characters required for email id,");
            }
            if (aliasTaken(user, email, existingId)) {
                errors.append("User having this Email Id :").append(email).append(" already exist.,");
            }
        }
        if (notBlank(email1)) {
            if (!EMAIL.matcher(email1).matches()) {
                errors.append("Please fill valid  email id1,");
            }
            if (email1.length() > 50) {
                errors.append("Maximum 50 characters required for email id1,");
            }
        }
        if (notBlank(name)) {
            if (!NAME.matcher(name).matches()) {
                errors.append("Please fill alphabets for first name,");
            }
            if (name.length() > 50) {
                errors.append("Maximum 50 characters required for first name,");
            }
        }
        String[] phone = phones.isEmpty() ? new String[]{"", ""} : splitPhone(phones.get(0));
        String[] phone2 = phones.size() > 1 && notBlank(phones.get(1)) ? splitPhone(phones.get(1)) : new String[]{null, null};
        if (!phones.isEmpty() && (phone[1] == null || !DIGITS.matcher(phone[1]).matches())) {
            errors.append("Please fill valid mobile no1.,");
        }
        if (phone2[1] != null && !DIGITS.matcher(phone2[1]).matches()) {
            errors.append("Please fill valid  mobile no2.,");
        }
        if (request.address() != null && request.address().length() > 250) {
            errors.append("Maximum 250 characters required for address,");
        }
        LocalDate joined = null;
        if (request.dateJoining() != null) {
            try {
                joined = LocalDate.parse(request.dateJoining(), JOINING_DATE);
            } catch (DateTimeParseException e) {
                mandatoryMissing = true;
            }
        }
        if (request.position() != null && (request.position() < 0 || request.position() > 2)) {
            mandatoryMissing = true;
        }
        if (mandatoryMissing) {
            errors.append("Please fill all mandatory fields,");
        }
        if (!errors.isEmpty()) {
            throw LegacyApiException.conflict(errors.toString());
        }
        String creditLimit = request.creditLimit() == null ? "" : request.creditLimit().toPlainString();
        return new Validated(name, email, email1, phone[0], phone[1], phone2[0], phone2[1], joined,
                request.position(), creditLimit);
    }

    /** {@code code-number}; a value without a code is kept as the number with no code. */
    private static String[] splitPhone(String value) {
        String[] parts = value.trim().split("-", 2);
        return parts.length == 2 ? parts : new String[]{null, parts[0]};
    }

    private boolean aliasTaken(PortalSessionUser user, String email, Integer exceptUserId) {
        Integer count = repository.countAliases(email, alias(user, email), exceptUserId == null ? -1 : exceptUserId);
        return count != null && count > 0;
    }

    private static String alias(PortalSessionUser user, String email) {
        return user.getAgencyCode().toUpperCase(Locale.ROOT) + ":" + email;
    }

    // ---------------------------------------------------------------- welcome e-mail

    /** 6-10 characters with at least one capital, two digits and one special character (legacy rule). */
    private static String newPassword() {
        String upper = "ABCDEFGHJKLMNPQRSTUVWXYZ";
        String lower = "abcdefghijkmnpqrstuvwxyz";
        String digits = "23456789";
        String special = "!@#$%^&*";
        int length = 8 + RANDOM.nextInt(3);
        List<Character> chars = new ArrayList<>();
        chars.add(upper.charAt(RANDOM.nextInt(upper.length())));
        chars.add(digits.charAt(RANDOM.nextInt(digits.length())));
        chars.add(digits.charAt(RANDOM.nextInt(digits.length())));
        chars.add(special.charAt(RANDOM.nextInt(special.length())));
        String all = upper + lower + digits;
        while (chars.size() < length) {
            chars.add(all.charAt(RANDOM.nextInt(all.length())));
        }
        Collections.shuffle(chars, RANDOM);
        StringBuilder password = new StringBuilder();
        chars.forEach(password::append);
        return password.toString();
    }

    /**
     * Legacy {@code agentActivation.html}: the new agent gets the login and initial password, the agency's first
     * contact is copied. The copy kept in TT_TS_EMAIL_NOTIFICATION has the password masked. Best effort: a mail
     * failure does not undo the creation (legacy behaviour).
     */
    private void sendWelcomeMail(PortalSessionUser user, Validated input, String password) {
        try {
            LocalDateTime now = LocalDateTime.now();
            String assets = properties.assetBaseUrl() + "/static/images/";
            Map<String, String> values = new LinkedHashMap<>();
            values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
            values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
            values.put("xxxAccountCode", HtmlUtils.htmlEscape(user.getAgencyCode()));
            values.put("xxxAccountName", "Agency Name:" + HtmlUtils.htmlEscape(String.valueOf(user.getAgencyName())));
            values.put("xxxAccountType", "Agency");
            values.put("xxxContactPersonName", HtmlUtils.htmlEscape(input.name()));
            values.put("xxxUserName", HtmlUtils.htmlEscape(input.email()));
            values.put("xxxHeaderContectNo", String.valueOf(properties.mail().adminContactNo()));
            values.put("xxxHeaderContectEmail", String.valueOf(properties.mail().adminContactEmail()));
            values.put("xxxCurrentYear", String.valueOf(now.getYear()));
            values.put("xxxDashboardLogoImg", assets + "dashboard_logo.jpg");
            values.put("xxxLoginURL", properties.frontendUrl());
            values.put("xxxShadowImg", assets + "shadow.jpg");
            values.put("xximage01xx", assets + "image_01.jpg");
            values.put("xxxMailImg", assets + "mail.png");
            values.put("xxxPhoneImg", assets + "phn.png");

            Map<String, String> withPassword = new LinkedHashMap<>(values);
            withPassword.put("xxxPassWord", HtmlUtils.htmlEscape(password));
            values.put("xxxPassWord", "********");
            String subject = "Agent created successfully";
            Optional<String> agencyContact = repository.findAgencyContactEmail(user.getAgencyCode());
            boolean sent = mail.sendHtml(subject, mail.render("mail/agentActivation.html", withPassword),
                    List.of(input.email()), agencyContact.map(List::of).orElse(List.of()));
            mail.record(new MailService.Notification(subject, input.email(), properties.mail().fromAddress(),
                    mail.render("mail/agentActivation.html", values), sent ? MailService.STATUS_SENT : MailService.STATUS_QUEUED,
                    user.getAgencyCode(), EMAIL_OPERATION_AGENT_CREATED));
        } catch (RuntimeException e) {
            log.error("[TravelAgentService][sendWelcomeMail] agency {}", user.getAgencyCode(), e);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** The agency's group id ({@code TT_TS_AGENT_STAFF.ORGANIZATION_ID} holds it). */
    private static int groupId(PortalSessionUser user) {
        return Integer.parseInt(user.getAgentId());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String blankToNull(String value) {
        return notBlank(value) ? value : null;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}

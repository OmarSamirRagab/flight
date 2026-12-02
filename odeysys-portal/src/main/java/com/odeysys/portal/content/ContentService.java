package com.odeysys.portal.content;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.MailService;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.content.ContentDtos.ContentFields;
import com.odeysys.portal.content.ContentDtos.FeedbackRequest;
import com.odeysys.portal.content.ContentDtos.PageSection;
import com.odeysys.portal.content.ContentDtos.PromotionDto;
import com.odeysys.portal.content.ContentDtos.StatusMessage;
import com.odeysys.portal.content.ContentDtos.TextSliderDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CMS pages and advertisements. Port of legacy {@code CMSApplicationServiceImpl} / {@code CMSAdvertisementDaoImpl}:
 * same tables ({@code TT_CMS_PAGE_SECTIONS}, {@code TT_ADVERTISEMENTS*}) and filters. Ads of an agent are chosen by the
 * country of the agency's parent company (session {@code countryId}); -11 means "all countries".
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContentService {

    static final String UNEXPECTED = "An unexpected error occurred. Please contact the administrator.";
    static final String SENT = "sent successfully";
    static final String NOT_SENT = "Failed to send";
    private static final String BRANCHES_SECTION_ID = "3";
    private static final String ALL_COUNTRIES = "-11";
    private static final String ACTIVE_AD = " AND CURRENT_DATE BETWEEN DATE(ad.START_DATE) AND DATE(ad.END_DATE) AND ad.STATUS = 1";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;
    private final MailService mail;
    private final PortalProperties properties;

    // ---------------------------------------------------------------- advertisements

    /** Dashboard promotions for the agent's country, or ads without countries. */
    public List<PromotionDto> promotions(int countryId) {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 0
                          AND (EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID AND c.COUNTRY_ID = ?)
                               OR NOT EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID))"""
                        + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    /** Login-page promotions (public): every active promotion not limited to the dashboard. */
    public List<PromotionDto> loginPromotions() {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 0 AND ad.IS_SHOWN_ON_DASHBOARD_ONLY = 0""" + ACTIVE_AD)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    /** Header announcements for the portal (system type 1 or 3, or unset). */
    public List<TextSliderDto> textSlider(int countryId) {
        return jdbc.sql("""
                        SELECT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 1 AND (ad.SYSTEM_TYPE IN (1, 3) OR ad.SYSTEM_TYPE IS NULL)
                          AND (EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c
                                       WHERE c.AD_ID = ad.AD_ID AND (c.COUNTRY_ID = ? OR c.COUNTRY_ID = %s))
                               OR NOT EXISTS (SELECT 1 FROM TT_ADVERTISEMENTS_COUNTRIES c WHERE c.AD_ID = ad.AD_ID))"""
                        .formatted(ALL_COUNTRIES) + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new TextSliderDto(rs.getString(1)))
                .list();
    }

    /** Ads on the flight search page; unlike the others, an ad must list the country (or -11). */
    public List<PromotionDto> searchAds(int countryId) {
        return jdbc.sql("""
                        SELECT DISTINCT adc.AD_CONTENT FROM TT_ADVERTISEMENTS ad
                        JOIN TT_ADVERTISEMENT_CONTENTS adc ON adc.AD_ID = ad.AD_ID
                        JOIN TT_ADVERTISEMENTS_COUNTRIES c ON c.AD_ID = ad.AD_ID
                        WHERE ad.AD_TYPE = 2 AND ad.SYSTEM_TYPE IN (1, 3) AND (c.COUNTRY_ID = ? OR c.COUNTRY_ID = %s)"""
                        .formatted(ALL_COUNTRIES) + ACTIVE_AD)
                .param(countryId)
                .query((rs, i) -> new PromotionDto(rs.getString(1)))
                .list();
    }

    // ---------------------------------------------------------------- CMS pages (public)

    private static final String SECTION_COLUMNS = """
            SELECT SECTION_ID, SECTION_HEADER, SECTION_SUB_HEADER, SECTION_DESCRIPTION, SECTION_BG_IMAGE,
                   SECTION_ITEMS, SECTION_ORDER
            FROM TT_CMS_PAGE_SECTIONS""";

    /** Sections of one of the six CMS pages, in display order. */
    public List<PageSection> page(int pageId) {
        if (pageId < 1 || pageId > 6) {
            throw LegacyApiException.serverError(UNEXPECTED);
        }
        try {
            return jdbc.sql(SECTION_COLUMNS + " WHERE PAGE_ID = ? ORDER BY SECTION_ORDER ASC")
                    .param(pageId)
                    .query((rs, i) -> section(rs))
                    .list();
        } catch (RuntimeException e) {
            log.error("[ContentService][page] page {}", pageId, e);
            throw LegacyApiException.serverError(UNEXPECTED);
        }
    }

    /** The branches section shown on the contact-us page; empty when it does not exist. */
    public Optional<PageSection> contactUs() {
        try {
            return jdbc.sql(SECTION_COLUMNS + " WHERE SECTION_ID = ?")
                    .param(BRANCHES_SECTION_ID)
                    .query((rs, i) -> section(rs))
                    .optional();
        } catch (RuntimeException e) {
            log.error("[ContentService][contactUs]", e);
            throw LegacyApiException.serverError(UNEXPECTED);
        }
    }

    private PageSection section(ResultSet rs) throws SQLException {
        String items = rs.getString(6);
        JsonNode itemsJson = items == null || items.isBlank() ? null : jsonMapper.readTree(items);
        return new PageSection(rs.getInt(1),
                new ContentFields(rs.getString(2), rs.getString(3), rs.getString(4)),
                rs.getString(5), itemsJson, (Integer) rs.getObject(7, Integer.class));
    }

    /** Contact-us form: e-mailed to the business address. */
    public StatusMessage sendFeedback(FeedbackRequest request) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("xxxFullName", HtmlUtils.htmlEscape(request.name()));
        values.put("xxxEmail", HtmlUtils.htmlEscape(request.email()));
        values.put("xxxSubject", HtmlUtils.htmlEscape(request.subject()));
        // Keep the user's line breaks; everything else is escaped.
        values.put("xxxMessage", HtmlUtils.htmlEscape(request.message())
                .replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br/>"));
        String body = mail.render("mail/feedback-email.html", values);
        if (!mail.sendHtml(request.subject(), body, List.of(properties.mail().contactUsTo()))) {
            throw LegacyApiException.serverError(NOT_SENT);
        }
        return new StatusMessage(200, "200", SENT);
    }
}

package com.odeysys.portal.content.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.content.dto.FeedbackRequest;
import com.odeysys.portal.content.dto.PageSection;
import com.odeysys.portal.content.dto.PromotionDto;
import com.odeysys.portal.content.dto.StatusMessage;
import com.odeysys.portal.content.dto.TextSliderDto;
import com.odeysys.portal.content.repository.ContentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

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

    private final ContentRepository repository;
    private final MailService mail;
    private final PortalProperties properties;

    // ---------------------------------------------------------------- advertisements

    /** Dashboard promotions for the agent's country, or ads without countries. */
    public List<PromotionDto> promotions(int countryId) {
        return repository.findPromotions(countryId);
    }

    /** Login-page promotions (public): every active promotion not limited to the dashboard. */
    public List<PromotionDto> loginPromotions() {
        return repository.findLoginPromotions();
    }

    /** Header announcements for the portal (system type 1 or 3, or unset). */
    public List<TextSliderDto> textSlider(int countryId) {
        return repository.findTextSlider(countryId);
    }

    /** Ads on the flight search page; unlike the others, an ad must list the country (or -11). */
    public List<PromotionDto> searchAds(int countryId) {
        return repository.findSearchAds(countryId);
    }

    // ---------------------------------------------------------------- CMS pages (public)

    /** Sections of one of the six CMS pages, in display order. */
    public List<PageSection> page(int pageId) {
        if (pageId < 1 || pageId > 6) {
            throw LegacyApiException.serverError(UNEXPECTED);
        }
        try {
            return repository.findPageSections(pageId);
        } catch (RuntimeException e) {
            log.error("[ContentService][page] page {}", pageId, e);
            throw LegacyApiException.serverError(UNEXPECTED);
        }
    }

    /** The branches section shown on the contact-us page; empty when it does not exist. */
    public Optional<PageSection> contactUs() {
        try {
            return repository.findSection(BRANCHES_SECTION_ID);
        } catch (RuntimeException e) {
            log.error("[ContentService][contactUs]", e);
            throw LegacyApiException.serverError(UNEXPECTED);
        }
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

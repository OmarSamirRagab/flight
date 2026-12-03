package com.odeysys.portal.content.controller;

import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.content.dto.FeedbackRequest;
import com.odeysys.portal.content.dto.PageSection;
import com.odeysys.portal.content.dto.PromotionDto;
import com.odeysys.portal.content.dto.StatusMessage;
import com.odeysys.portal.content.dto.TextSliderDto;
import com.odeysys.portal.content.service.ContentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * CMS and advertisements; same paths as legacy {@code CMSControllerPortalV2} and {@code AdvertisementController}.
 * {@code /v2/cms/**} and {@code /v2/advertisement/login-promotions} are public (login and info pages).
 */
@RestController
@RequiredArgsConstructor
public class ContentController {

    private final ContentService contentService;

    @GetMapping("/v2/advertisement/promotions")
    public List<PromotionDto> promotions(@AuthenticationPrincipal PortalSessionUser agent) {
        return contentService.promotions(countryOf(agent));
    }

    @GetMapping("/v2/advertisement/login-promotions")
    public List<PromotionDto> loginPromotions() {
        return contentService.loginPromotions();
    }

    @GetMapping("/v2/advertisement/text-slider")
    public List<TextSliderDto> textSlider(@AuthenticationPrincipal PortalSessionUser agent) {
        return contentService.textSlider(countryOf(agent));
    }

    @GetMapping("/v2/advertisement/search-ads")
    public List<PromotionDto> searchAds(@AuthenticationPrincipal PortalSessionUser agent) {
        return contentService.searchAds(countryOf(agent));
    }

    @GetMapping("/v2/cms/page/{pageId}")
    public List<PageSection> page(@PathVariable Integer pageId) {
        return contentService.page(pageId);
    }

    /** No section: 200 with an empty body, like legacy. */
    @GetMapping("/v2/cms/contact-us")
    public ResponseEntity<PageSection> contactUs() {
        return contentService.contactUs().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.ok().build());
    }

    @PostMapping("/v2/cms/contact-us")
    public StatusMessage sendFeedback(@RequestBody @Valid FeedbackRequest request) {
        return contentService.sendFeedback(request);
    }

    /** The agent's country (the agency's parent company country). */
    private static int countryOf(PortalSessionUser agent) {
        return agent.getCountryId() == null ? 0 : Integer.parseInt(agent.getCountryId());
    }
}

package com.odeysys.portal.quotation.service;

import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.repository.OfferStore;
import com.odeysys.common.messaging.service.MailService;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.booking.dto.FareConfirmationOffer;
import com.odeysys.portal.quotation.dto.MessageResponse;
import com.odeysys.portal.quotation.dto.QuotationPax;
import com.odeysys.portal.quotation.dto.SendQuoteRequest;
import com.odeysys.portal.quotation.repository.QuotationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code POST /v2/quotation/send-quotation-mail}: e-mails the selected search offers to the client. Port of legacy
 * {@code QuotationServiceV2Impl.preSendQuote} / {@code sendQuote}; nothing is saved. The offers are the server's copy
 * from the search (owner-checked), never the browser's.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QuotationMailService {

    static final String MSG_PREPARE_FAILED = "Failed to prepare data for quote.";
    static final String MSG_SEND_FAILED = "Failed to send quotation email.";
    static final String MSG_SENT = "Your quotation has been sent.";
    static final String MSG_NO_BRANCH_EMAIL = "There is no email configured in your branch. Please Contact your Branch admin.";
    static final String MSG_TECHNICAL = "Quotation could not be sent, due to some technical errors.";

    private final OfferStore offerStore;
    private final QuotationRepository repository;
    private final QuoteMailRenderer renderer;
    private final MailService mailService;

    public MessageResponse send(PortalSessionUser user, SendQuoteRequest request) {
        QuotationPax pax = request == null ? null : request.passenger();
        // Legacy processQuotationModel: any missing piece answered 409 "Failed to prepare data for quote."
        if (pax == null || pax.phone() == null || pax.phone().split("-").length < 2 || pax.email() == null
                || pax.email().isEmpty() || request.flightSearchResponse() == null
                || request.flightSearchResponse().offers() == null
                || request.flightSearchResponse().offers().isEmpty()) {
            throw new LegacyErrorModelException(409, MSG_PREPARE_FAILED);
        }
        List<QuoteMailRenderer.QuotedOffer> offers = new ArrayList<>();
        for (Map.Entry<String, FareConfirmationOffer> entry : request.flightSearchResponse().offers().entrySet()) {
            OfferStore.StoredOffer stored = offerStore.find(entry.getKey(), user.getAgencyCode()).orElse(null);
            if (stored == null) {
                log.warn("[QuotationMailService][send] offer {} not found or expired", entry.getKey());
                throw new LegacyErrorModelException(409, MSG_PREPARE_FAILED);
            }
            offers.add(new QuoteMailRenderer.QuotedOffer(stored.offer(), agentMarkup(entry.getValue())));
        }

        Optional<Optional<String>> branchEmail = user.getBranchCode() == null ? Optional.empty()
                : repository.findBranchEmail(user.getBranchCode());
        if (branchEmail.isEmpty()) {
            return new MessageResponse(MSG_TECHNICAL);
        }
        if (branchEmail.get().map(String::isEmpty).orElse(true)) {
            return new MessageResponse(MSG_NO_BRANCH_EMAIL);
        }
        try {
            String html = renderer.render(offers, user, pax.firstName());
            String brand = repository.findBrandName(user.getBrandId())
                    .map(name -> "Odeysys".equalsIgnoreCase(name) ? "NDC" : name).orElse(null);
            // Sent once, never retried; legacy answered "sent" whatever the messaging service said.
            boolean sent = mailService.sendHtml(brand + " || Flight Quotation", html, pax.email());
            if (!sent) {
                log.error("[QuotationMailService][send] quote mail to {} recipients NOT SENT (user={})",
                        pax.email().size(), user.getUserId());
            }
            return new MessageResponse(MSG_SENT);
        } catch (RuntimeException e) {
            log.error("[QuotationMailService][send] quote mail failed", e);
            throw new LegacyErrorModelException(409, MSG_SEND_FAILED);
        }
    }

    /** The agent's on-the-fly markup of the offer; missing or negative counts 0. */
    static BigDecimal agentMarkup(FareConfirmationOffer offer) {
        if (offer == null || offer.priceDetails() == null || offer.priceDetails().onFlyMarkupAmount() == null
                || offer.priceDetails().onFlyMarkupAmount().amount() == null
                || offer.priceDetails().onFlyMarkupAmount().amount().signum() < 0) {
            return BigDecimal.ZERO;
        }
        return offer.priceDetails().onFlyMarkupAmount().amount();
    }
}

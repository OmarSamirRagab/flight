package com.odeysys.portal.topup;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.messaging.MailService;
import com.odeysys.common.settings.SystemSettingService;
import com.odeysys.common.config.WebProperties;
import com.odeysys.portal.auth.session.PortalSessionUser;
import com.odeysys.portal.config.PortalProperties;
import com.odeysys.portal.file.AttachmentStore;
import com.odeysys.portal.topup.TopUpLedger.StoredTopUp;
import com.odeysys.portal.topup.TopUpLedger.TopUp;
import com.odeysys.portal.topup.gateway.FawryClient;
import com.odeysys.portal.topup.gateway.MpgsClient;
import com.odeysys.portal.topup.gateway.PaymentGatewayProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Wallet top-up payments: cash (receipt, approved later by finance), card through Banque Misr (gateway 14) or Credit
 * Agricole (16), and Fawry. Port of legacy {@code PaymentAppServiceImpl} / {@code TopupService} /
 * {@code TopUpServiceOnline} with these fixes:
 * <ul>
 *   <li>the card surcharge is computed here from configuration (legacy took the percentage from the browser, so a
 *       negative value made a 1,000 top-up cost 10);</li>
 *   <li>a card payment is confirmed only for the transaction named in the request, of the caller's agency, with the
 *       gateway's proof compared in constant time, and only once (an atomic status change); legacy validated one
 *       transaction and then completed the one stored in the session;</li>
 *   <li>the captured amount must equal the expected total;</li>
 *   <li>a Fawry callback is re-checked with Fawry and its paid amount compared before anything is marked paid.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TopUpPaymentService {

    static final int CASH = 1;
    static final int BANQUE_MISR = 14;
    static final int CREDIT_AGRICOLE = 16;
    static final String MODE_NOT_ENABLED = "This payment method is not enabled for top-up.";
    static final String NOT_COMPLETED = "The bank payment was not completed.";
    static final String NOT_STARTED = "The bank payment could not be started. Please try again later.";
    static final String INVALID_AMOUNT = "Please enter a valid amount.";
    static final int EMAIL_OPERATION_TOP_UP = 19;

    private final TopUpLedger ledger;
    private final AttachmentStore attachments;
    private final MpgsClient mpgs;
    private final FawryClient fawry;
    private final PaymentGatewayProperties gatewayProperties;
    private final MailService mail;
    private final JdbcClient jdbc;
    private final SystemSettingService settings;
    private final PortalProperties portalProperties;
    private final WebProperties webProperties;

    /** Legacy {@code payment.surcharge}: card surcharge percentage for gateways 14 and 16. */
    @Value("${odeysys.portal.payment.surcharge:0}")
    private double surchargePercent;

    // ---------------------------------------------------------------- DTOs (legacy names and order)

    /** Legacy {@code TopUpPaymentResponse}; amount is {@code String.valueOf(double)}. */
    public record PaymentResult(String referenceNo, String amount, String transactionId, String status) {
        static PaymentResult empty() {
            return new PaymentResult(null, null, null, null);
        }
    }

    /** Legacy {@code BankMisrTopUpResponse}. */
    public record GatewaySession(String merchant, String transactionId, String sessionId, String amount, String orderId,
                                 String returnUrl, String currency, String checkoutScriptUrl) {
    }

    /** Legacy {@code TopUpResponseDto} (superclass fields first). */
    public record FawryResult(int statusCode, String message, String referenceNo, String transactionId, double amount,
                              String currency, String paymentGatewayReferenceNumber, String redirectUrl) {
    }

    public record CashRequest(Double amount, Double surChargeAmount, String receiptNo, Integer paymentType,
                              String remarks, String fileId) {
    }

    public record CardRequest(String currencyCode, Double amount, Double surChargeAmount, String returnUrl,
                              String cancelUrl) {
    }

    public record FawryRequest(Double amount, Double surChargeAmount, String phoneNo, String email, String remarks) {
    }

    public record FawryCallback(String merchantRefNumber, String fawryRefNumber, String orderStatus, Double paymentAmount,
                                String messageSignature) {
    }

    private static final List<String> PAYMENT_TYPE_NAMES = List.of("BANK_TRANSFER", "BANK_DEPOSIT", "CASH_DEPOSIT",
            "DISCOUNT", "REFUND", "COMPENSATION", "QR_CODE_DEPOSIT");

    // ---------------------------------------------------------------- cash

    @Transactional
    public PaymentResult cash(PortalSessionUser user, CashRequest request, String jsessionId) {
        requireModeEnabled(user, CASH);
        double amount = validAmount(request.amount());
        String documentPath = request.fileId() == null || request.fileId().isBlank() ? null
                : attachments.store(request.fileId(), "TopUp", user.getAgencyCode());
        TopUp topUp = ledger.start(user, amount, 0, CASH, request.receiptNo(), request.remarks(), documentPath, jsessionId);
        String paymentType = request.paymentType() == null || request.paymentType() < 0
                || request.paymentType() >= PAYMENT_TYPE_NAMES.size() ? "null" : PAYMENT_TYPE_NAMES.get(request.paymentType());
        ledger.finish(user, topUp, true, CASH, request.receiptNo(), paymentType, 0);
        sendTopUpMail(user, topUp, documentPath);
        return new PaymentResult(topUp.tpRefNo(), String.valueOf(amount), topUp.transactionId(), "Success");
    }

    // ---------------------------------------------------------------- card (Banque Misr 14, Credit Agricole 16)

    @Transactional
    public GatewaySession startCard(PortalSessionUser user, int gateway, CardRequest request, String jsessionId) {
        requireModeEnabled(user, gateway);
        double amount = validAmount(request.amount());
        // The surcharge is the configured percentage; the browser's value is ignored.
        double surcharge = round2(amount * surchargePercent / 100);
        String currency = user.getAgencyCurrency();
        PaymentGatewayProperties.MpgsAccount account = mpgs.account(accountKey(gateway), currency)
                .orElseThrow(() -> LegacyApiException.badRequest(NOT_STARTED));

        TopUp topUp = ledger.start(user, amount, surcharge, gateway, null, null, null, jsessionId);
        boolean hosted = gateway == CREDIT_AGRICOLE;
        String returnUrl = null;
        String cancelUrl = null;
        if (hosted) {
            returnUrl = withTxnRef(allowedRedirect(request.returnUrl())
                    .orElse(portalProperties.frontendUrl()), topUp.transactionId());
            cancelUrl = allowedRedirect(request.cancelUrl()).orElse(null);
        }
        MpgsClient.Session session = mpgs.createSession(account, hosted, topUp.transactionId(), topUp.orderId(),
                BigDecimal.valueOf(topUp.total()), currency, returnUrl, cancelUrl);
        ledger.logGatewayCall(topUp.transactionId(), 0, "Session", session.rawResponse());
        if (!session.created()) {
            ledger.setPaymentStatus(topUp.transactionPk(), TopUpLedger.PAYMENT_FAILED);
            ledger.finish(user, topUp, false, gateway, null, null, 0);
            throw LegacyApiException.badRequest(NOT_STARTED);
        }
        ledger.storeGatewaySession(topUp.transactionPk(), session.sessionId(), session.successIndicator());
        return new GatewaySession(account.merchant(), topUp.transactionId(), session.sessionId(),
                BigDecimal.valueOf(topUp.total()).setScale(2, RoundingMode.HALF_UP).toPlainString(), topUp.orderId(), "",
                currency, hosted ? checkoutScript(account.sessionUrl()) : null);
    }

    /**
     * The browser came back from the gateway. Completes the payment once: the proof must match, then the order is
     * captured. Returns null when the payment was not completed (the controller answers per gateway, as legacy).
     */
    @Transactional
    public PaymentResult finishCard(PortalSessionUser user, int gateway, String txnRef, String resultIndicator) {
        StoredTopUp stored = ledger.findByTransactionId(user.getAgencyCode(), txnRef).orElse(null);
        if (stored == null || stored.gatewayId() != gateway) {
            return null;
        }
        TopUp topUp = stored.topUp();
        if (stored.paymentStatus() == TopUpLedger.PAYMENT_SUCCESS) {
            // Already completed (e.g. the page was reloaded): answer the same result, do nothing twice.
            return new PaymentResult(topUp.tpRefNo(), String.valueOf(topUp.amount()), topUp.transactionId(), "Success");
        }
        if (stored.successIndicator() == null || stored.successIndicator().isBlank() || resultIndicator == null
                || !MessageDigest.isEqual(stored.successIndicator().trim().getBytes(StandardCharsets.UTF_8),
                resultIndicator.trim().getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        if (!ledger.claim(topUp.transactionPk(), TopUpLedger.PAYMENT_INITIATED, TopUpLedger.PAYMENT_AUTHORIZING)) {
            return null;
        }
        PaymentGatewayProperties.MpgsAccount account = mpgs.account(accountKey(gateway), topUp.currency()).orElse(null);
        MpgsClient.Capture capture = account == null ? new MpgsClient.Capture(false, null, null, null, null, null)
                : mpgs.capture(account, topUp.transactionId(), BigDecimal.valueOf(topUp.total()), topUp.currency());
        ledger.logGatewayCall(topUp.transactionId(), 1, "Authorization", capture.rawOrder());
        ledger.logGatewayCall(topUp.transactionId(), 2, "Capture", capture.rawCapture());
        ledger.storeGatewayResult(topUp.transactionPk(), null, capture.orderStatus(), capture.authorizationCode(), null,
                capture.receipt());
        int status = capture.captured() ? TopUpLedger.PAYMENT_SUCCESS
                : "CANCELLED".equals(capture.orderStatus()) ? TopUpLedger.PAYMENT_CANCELLED : TopUpLedger.PAYMENT_FAILED;
        ledger.setPaymentStatus(topUp.transactionPk(), status);
        ledger.finish(user, topUp, capture.captured(), gateway, capture.receipt(), null, 0);
        if (!capture.captured()) {
            return new PaymentResult(topUp.tpRefNo(), String.valueOf(topUp.amount()), topUp.transactionId(), "Failed");
        }
        sendTopUpMail(user, topUp, null);
        return new PaymentResult(topUp.tpRefNo(), String.valueOf(topUp.amount()), topUp.transactionId(), "Success");
    }

    // ---------------------------------------------------------------- Fawry

    @Transactional
    public FawryResult startFawry(PortalSessionUser user, FawryRequest request, String jsessionId) {
        double amount = validAmount(request.amount());
        TopUp topUp = ledger.start(user, amount, 0, 0, null, request.remarks(), null, jsessionId);
        String merchantRef = uuidBase64();
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        org.springframework.jdbc.support.GeneratedKeyHolder key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO ONLINE_PAYMENT_DETAILS
                            (UUID, CREATED_BY, ORGANIZATION_ID, TRABSACTION_ID, TP_REF_NO, ORDER_ID, AMOUNT, CURRENCY,
                             PAYMENT_ACTION, PAYMENT_GATEWAY, PAYMENT_STATUS, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'TOP_UP', 'FAWRY', 'PAYMENT_PENDING', ?, ?)""")
                .params(merchantRef, user.getUserId(), user.getAgencyCode(), topUp.transactionId(), topUp.tpRefNo(),
                        topUp.orderId(), amount, topUp.currency(), now, now)
                .update(key, "ID");
        int hours = settings.getValue("FAWRY_TOPUP_EXPIRATION").map(v -> Integer.parseInt(v.trim())).orElse(24);
        FawryClient.Charge charge = fawry.charge(merchantRef, user.getUserId(), request.phoneNo(), request.email(),
                BigDecimal.valueOf(amount), System.currentTimeMillis() + hours * 3_600_000L);
        if (!charge.ok()) {
            ledger.setPaymentStatus(topUp.transactionPk(), TopUpLedger.PAYMENT_FAILED);
            throw new FawryException(charge.message());
        }
        jdbc.sql("INSERT INTO FAWRY_PAYMENT_DETAILS (ONLINE_PAYMENT_DETAILS_ID, REFERENCE_NUMBER) VALUES (?, ?)")
                .params(key.getKey().longValue(), charge.referenceNumber()).update();
        jdbc.sql("""
                        INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT
                            (RECEIPT_NO, CUSTOMER_CODE, AMOUNT, CREATION_DATE, CREATED_BY, REVERSE_AMOUNT, PAYMENT_MODE,
                             BANK_REF_NO, PAYMENT_TYPE, ODEYSYS_STATUS, VERIFIED, SYNC_WITH_NTT_STATUS)
                        VALUES (?, ?, ?, ?, ?, 0, 'A', ?, 'Fawry', 6, 'P', 0)""")
                .params(topUp.tpRefNo(), user.getAgencyCode(), amount, now, String.valueOf(user.getUserId()),
                        charge.referenceNumber())
                .update();
        return new FawryResult(200, null, topUp.tpRefNo(), topUp.transactionId(),
                charge.amount() == null ? amount : charge.amount().doubleValue(), topUp.currency(),
                charge.referenceNumber(), "");
    }

    /** Fawry reports a payment. Trusted only after Fawry's own status says PAID for the stored amount. */
    @Transactional
    public void fawryCallback(FawryCallback callback) {
        record Payment(long id, int userId, String agencyCode, String transactionId, String tpRefNo, double amount,
                       String status, String reference) {
        }
        Payment payment = jdbc.sql("""
                        SELECT o.ID, o.CREATED_BY, o.ORGANIZATION_ID, o.TRABSACTION_ID, o.TP_REF_NO, o.AMOUNT,
                               o.PAYMENT_STATUS, f.REFERENCE_NUMBER
                        FROM ONLINE_PAYMENT_DETAILS o JOIN FAWRY_PAYMENT_DETAILS f ON f.ONLINE_PAYMENT_DETAILS_ID = o.ID
                        WHERE o.UUID = ?""")
                .param(callback.merchantRefNumber())
                .query((rs, i) -> new Payment(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getDouble(6), rs.getString(7), rs.getString(8)))
                .optional().orElseThrow(() -> LegacyApiException.badRequest("No payment Found !"));
        if (!payment.reference().equals(callback.fawryRefNumber())) {
            throw LegacyApiException.badRequest("Your Request is not valid !");
        }
        FawryClient.Status status = fawry.status(callback.merchantRefNumber());
        boolean paid = status.known() && "PAID".equalsIgnoreCase(status.orderStatus())
                && status.paymentAmount() != null
                && status.paymentAmount().compareTo(BigDecimal.valueOf(payment.amount()).setScale(2, RoundingMode.HALF_UP)) == 0;
        if (!paid || "PAID".equals(payment.status())) {
            return;
        }
        StoredTopUp stored = ledger.findByTransactionId(payment.agencyCode(), payment.transactionId()).orElse(null);
        if (stored == null || !ledger.claim(stored.topUp().transactionPk(), TopUpLedger.PAYMENT_INITIATED,
                TopUpLedger.PAYMENT_SUCCESS)) {
            return;
        }
        PortalSessionUser owner = PortalSessionUser.builder().userId(payment.userId()).agencyCode(payment.agencyCode())
                .userType(3).roundUpStatus(1).actualDecimalCount(2).products(List.of()).build();
        ledger.finish(owner, stored.topUp(), true, 0, null, null, 0, false);
        // The advance credit was written at request time (status 6 = payment pending): now ready for approval.
        jdbc.sql("UPDATE ODEYSYS_AGENCY_ADVANCE_CREDIT SET ODEYSYS_STATUS = 0 WHERE RECEIPT_NO = ? AND PAYMENT_TYPE = 'Fawry'")
                .param(payment.tpRefNo()).update();
        jdbc.sql("UPDATE ONLINE_PAYMENT_DETAILS SET PAYMENT_STATUS = 'PAID', LAST_MOD_TIME = ? WHERE ID = ?")
                .params(Timestamp.valueOf(LocalDateTime.now()), payment.id()).update();
    }

    public static class FawryException extends RuntimeException {
        public FawryException(String message) {
            super(message);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Legacy assertPaymentModeAllowed: a mode the agency limited to bookings cannot be used for top-up. */
    private void requireModeEnabled(PortalSessionUser user, int paymentMode) {
        Integer bookingOnly = jdbc.sql("""
                        SELECT COUNT(*) FROM TT_ORG_PAYMENT_OPTION WHERE ORGANIZATION_ID = ? AND PAYMENT_OPTION = ?
                          AND USAGE_SCOPE = 1""")
                .params(user.getAgencyCode(), paymentMode).query(Integer.class).single();
        if (bookingOnly != null && bookingOnly > 0) {
            throw LegacyApiException.badRequest(MODE_NOT_ENABLED);
        }
    }

    private static double validAmount(Double amount) {
        if (amount == null || amount.isNaN() || amount.isInfinite() || amount <= 0) {
            throw LegacyApiException.badRequest(INVALID_AMOUNT);
        }
        return round2(amount);
    }

    private static String accountKey(int gateway) {
        return gateway == BANQUE_MISR ? "banque-misr" : "credit-agricole";
    }

    /** A redirect target is accepted only on one of the frontend origins. */
    private java.util.Optional<String> allowedRedirect(String url) {
        if (url == null || url.isBlank()) {
            return java.util.Optional.empty();
        }
        try {
            URI uri = URI.create(url);
            String origin = uri.getScheme() + "://" + uri.getAuthority();
            return webProperties.allowedOrigins().contains(origin) ? java.util.Optional.of(url) : java.util.Optional.empty();
        } catch (IllegalArgumentException e) {
            return java.util.Optional.empty();
        }
    }

    private static String withTxnRef(String url, String transactionId) {
        return url + (url.contains("?") ? "&" : "?") + "txnref=" + transactionId;
    }

    private static String checkoutScript(String sessionUrl) {
        URI uri = URI.create(sessionUrl);
        return uri.getScheme() + "://" + uri.getAuthority() + "/static/checkout/checkout.min.js";
    }

    private static String uuidBase64() {
        UUID uuid = UUID.randomUUID();
        ByteBuffer buffer = ByteBuffer.allocate(16);
        buffer.putLong(uuid.getMostSignificantBits());
        buffer.putLong(uuid.getLeastSignificantBits());
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    private static double round2(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Legacy top-up mail ("Regarding TopUp Update for Organization ..."), receipt attached for cash. Best effort. */
    private void sendTopUpMail(PortalSessionUser user, TopUp topUp, String documentPath) {
        try {
            LocalDateTime now = LocalDateTime.now();
            String assets = portalProperties.assetBaseUrl() + "/static/images/";
            String currency = topUp.currency();
            Map<String, String> values = new LinkedHashMap<>();
            values.put("xxxCreationDate", now.format(DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)));
            values.put("xxxCreationDay", now.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)));
            values.put("xxxCurrentYear", String.valueOf(now.getYear()));
            values.put("xxxAccountName", "Organization Name:" + HtmlUtils.htmlEscape(String.valueOf(user.getBranchName())));
            values.put("xxxContactPersonName", HtmlUtils.htmlEscape(String.valueOf(user.getAgentName())));
            values.put("xxxBodyMsg", "Your Top up request has been created and send to for approval!!");
            values.put("xxxTransactionId", topUp.transactionId());
            values.put("xxxBankReceiptId", "Topup Reference Number:" + topUp.tpRefNo());
            values.put("xxxTopUpAmt", currency + " " + topUp.amount());
            values.put("xxxsurcharge", currency + " " + topUp.surcharge());
            values.put("xxxtopuptotalAmount", currency + " " + topUp.total());
            values.put("xxxContactNo", String.valueOf(portalProperties.mail().adminContactNo()));
            values.put("xxxContactEmailId", String.valueOf(portalProperties.mail().adminContactEmail()));
            values.put("xxxDashboardLogoImg", assets + "dashboard_logo.jpg");
            values.put("xxxShadowImg", assets + "shadow.jpg");
            values.put("xximage06xx", assets + "image_06.jpg");
            values.put("xxxMailImg", assets + "mail.png");
            values.put("xxxPhoneImg", assets + "phn.png");
            String subject = "Regarding TopUp Update for Organization " + user.getBranchName();
            String body = mail.render("mail/topUpRequest.html", values);
            String cc = jdbc.sql("SELECT EMAIL FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ? AND EMAIL IS NOT NULL LIMIT 1")
                    .param(user.getAgencyCode()).query(String.class).optional().orElse(null);
            boolean sent = mail.sendHtml(subject, body, List.of(user.getEmail()),
                    cc == null || cc.equalsIgnoreCase(user.getEmail()) ? List.of() : List.of(cc));
            long id = mail.record(new MailService.Notification(subject, user.getEmail(),
                    portalProperties.mail().fromAddress(), body, MailService.STATUS_SENT, user.getAgencyCode(),
                    EMAIL_OPERATION_TOP_UP));
            mail.markSent(id, sent);
            if (documentPath != null) {
                log.debug("[TopUpPaymentService][sendTopUpMail] receipt stored at {}", documentPath);
            }
        } catch (RuntimeException e) {
            log.error("[TopUpPaymentService][sendTopUpMail] top-up {}", topUp.tpRefNo(), e);
        }
    }
}

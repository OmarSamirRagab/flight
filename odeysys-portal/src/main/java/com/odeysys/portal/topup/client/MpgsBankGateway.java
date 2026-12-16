package com.odeysys.portal.topup.client;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.portal.topup.client.PaymentGatewayProperties.MpgsAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Booking payments on the Mastercard accounts top-up uses (port of legacy {@code BanqueMisrPaymentUtil} and
 * {@code CreditAgricolePaymentUtil}). The gateway's order id is our transaction id. A capture or release without a clear
 * answer is settled by reading the order once more, never by sending it again.
 * <p>
 * Different from legacy: the authorized amount and currency are checked before the booking (legacy captured whatever
 * was authorized and compared afterwards; for Banque Misr the browser sets that amount), and the release targets the
 * authorization, not the order's first transaction (the 3-D Secure one).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MpgsBankGateway implements BankGateway {

    private final MpgsClient mpgs;

    @Override
    public boolean available(PaymentMode mode, String currency) {
        return account(mode, currency).isPresent();
    }

    @Override
    public Optional<Session> open(Request request, String orderId, String returnUrl, String cancelUrl) {
        MpgsAccount account = account(request.mode(), request.currency()).orElse(null);
        if (account == null) {
            return Optional.empty();
        }
        boolean hosted = request.mode() == PaymentMode.CREDIT_AGRICOLE;
        BigDecimal amount = cents(request.amount());
        MpgsClient.Session session = mpgs.createSession(account, hosted, request.transactionId(), orderId, amount,
                request.currency(), hosted ? withTransaction(returnUrl, request.transactionId()) : null, cancelUrl);
        if (!session.created() || blank(session.sessionId()) || blank(session.successIndicator())) {
            log.error("[MpgsBankGateway][open] {} no session for {}", request.mode(), request.transactionId());
            return Optional.empty();
        }
        return Optional.of(new Session(account.merchant(), session.sessionId(), session.successIndicator(),
                amount.toPlainString(), hosted ? checkoutScript(account.sessionUrl()) : null));
    }

    @Override
    public Authorization verify(Request request) {
        MpgsClient.OrderState order = order(request).orElse(null);
        if (order == null) {
            return Authorization.UNREACHABLE;
        }
        boolean holdsMoney = positive(order.authorized()) || positive(order.captured());
        if (!holdsMoney || "CANCELLED".equals(order.status()) || !request.transactionId().equals(order.id())) {
            log.warn("[MpgsBankGateway][verify] {} is {} with nothing authorized", request.transactionId(),
                    order.status());
            return Authorization.NOT_AUTHORIZED;
        }
        if (positive(order.captured()) || !matches(order.authorized(), request)
                || !request.currency().equalsIgnoreCase(order.currency())) {
            log.error("[MpgsBankGateway][verify] {} authorized {} {} (captured {}), expected {} {}",
                    request.transactionId(), order.authorized(), order.currency(), order.captured(),
                    request.amount(), request.currency());
            return Authorization.WRONG_AMOUNT;
        }
        return Authorization.AUTHORIZED;
    }

    @Override
    public Settlement capture(Request request) {
        MpgsAccount account = account(request.mode(), request.currency()).orElseThrow();
        MpgsClient.Capture capture = mpgs.capture(account, request.transactionId(), request.amount(),
                request.currency());
        List<Call> calls = new ArrayList<>();
        add(calls, "Authorization", capture.rawOrder());
        add(calls, "Capture", capture.rawCapture());
        if (capture.captured()) {
            return new Settlement(Result.DONE, capture.orderStatus(), capture.authorizationCode(), capture.receipt(),
                    calls);
        }
        MpgsClient.OrderState order = order(request).orElse(null);
        Result result = order != null && matches(order.captured(), request) ? Result.DONE
                : order != null && capture.rawCapture() != null ? Result.REFUSED : Result.UNKNOWN;
        return new Settlement(result, order == null ? capture.orderStatus() : order.status(),
                capture.authorizationCode(), capture.receipt(), calls);
    }

    @Override
    public Settlement release(Request request) {
        MpgsAccount account = account(request.mode(), request.currency()).orElseThrow();
        MpgsClient.OrderState order = order(request).orElse(null);
        List<Call> calls = new ArrayList<>();
        if (order == null) {
            return new Settlement(Result.UNKNOWN, null, null, null, calls);
        }
        add(calls, "Verify", order.raw());
        if (order.authorizationId() == null) {
            return new Settlement(Result.REFUSED, order.status(), null, null, calls);
        }
        MpgsClient.Release release = mpgs.release(account, request.transactionId(), order.authorizationId());
        add(calls, "VOID", release.raw());
        if (release.released()) {
            return new Settlement(Result.DONE, release.orderStatus(), null, null, calls);
        }
        MpgsClient.OrderState after = order(request).orElse(null);
        Result result = after != null && "CANCELLED".equals(after.status()) ? Result.DONE
                : after != null && release.answered() ? Result.REFUSED : Result.UNKNOWN;
        return new Settlement(result, after == null ? null : after.status(), null, null, calls);
    }

    private Optional<MpgsClient.OrderState> order(Request request) {
        return account(request.mode(), request.currency())
                .flatMap(account -> mpgs.order(account, request.transactionId()));
    }

    /** An account without URLs or user is not configured (the environment variables default to empty). */
    private Optional<MpgsAccount> account(PaymentMode mode, String currency) {
        String key = mode == PaymentMode.BANQUE_MISR ? "banque-misr" : "credit-agricole";
        return mpgs.account(key, currency).filter(a -> !blank(a.sessionUrl()) && !blank(a.orderUrl())
                && !blank(a.captureUrl()) && !blank(a.merchant()) && !blank(a.username()));
    }

    private static boolean matches(BigDecimal amount, Request request) {
        return amount != null && amount.compareTo(cents(request.amount())) == 0;
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private static void add(List<Call> calls, String type, String raw) {
        if (raw != null) {
            calls.add(new Call(type, raw));
        }
    }

    private static String withTransaction(String url, String transactionId) {
        return url + (url.contains("?") ? "&" : "?") + "txnref=" + transactionId;
    }

    private static String checkoutScript(String sessionUrl) {
        URI uri = URI.create(sessionUrl);
        return uri.getScheme() + "://" + uri.getAuthority() + "/static/checkout/checkout.min.js";
    }

    private static boolean positive(BigDecimal amount) {
        return amount != null && amount.signum() > 0;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}

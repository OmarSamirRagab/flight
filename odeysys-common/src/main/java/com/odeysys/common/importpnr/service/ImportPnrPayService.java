package com.odeysys.common.importpnr.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.PaidBookingStarter;
import com.odeysys.common.bookingpayment.service.PaymentCalculator;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.connector.ImportPnrConnector.Remarks;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.service.BookingIds;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.HoldBookingRowsBuilder;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrSessionStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Pays an imported PNR and has it ticketed: port of legacy {@code payImportPnr} over {@link BookingPaymentEngine},
 * which issues the ticket only once the wallet covers it or the bank authorized it, and never twice.
 * <p>
 * Everything that can refuse the request is checked before anything is saved. The token is used up right after saving
 * and before any money or supplier call, so a repeated request cannot pay the PNR again.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportPnrPayService {

    static final String MSG_TICKETED = "This PNR already ticketed!";
    static final String MSG_NOT_PRICED = "Please confirm the fare of this PNR before paying it.";
    static final String MSG_BANK_NOT_AVAILABLE = "The bank payment could not be started. Please try again later.";
    static final String MSG_AMOUNT = "There is some Error While doing Payment. Please try again later.";

    private final ImportPnrService imports;
    private final ImportPnrChecks checks;
    private final ImportPnrSessionStore sessions;
    private final ImportPnrTicketing ticketing;
    private final PassengerStepRepository organizations;
    private final BookingTravellerRepository countries;
    private final ExchangeRateService exchangeRates;
    private final PaidBookingStarter starter;
    private final WalletService wallet;
    private final BookingPaymentEngine engine;

    /**
     * @param surchargePercent bank charge % worked out on the server, 0 for the wallet
     * @param returnUrl        Credit Agricole only: checked page the bank sends the customer back to
     */
    public record Request(String token, BookingAgent agent, Payer payer, PaymentMode mode, BigDecimal surchargePercent,
                          boolean sendEmail, String returnUrl, String cancelUrl) {
    }

    /** @param session the bank page to open, null when the wallet paid */
    public record Placed(String orderId, String bookingRef, String transactionId, BankGateway.Session session) {
    }

    public Placed pay(Request request) {
        BookingAgent agent = request.agent();
        ImportPnrSession session = imports.load(agent.agencyCode(), agent.userId(), request.token());
        ImportedPnr pnr = session.pnr();
        FlightOffer offer = session.flight().offer();
        if (pnr.ticketed()) {
            throw LegacyApiException.conflict(MSG_TICKETED);
        }
        if (!session.rechecked()) {
            throw LegacyApiException.conflict(MSG_NOT_PRICED);
        }
        checks.checkNotBooked(pnr.supplierPnr(), agent.agencyCode(), agent.branchCode());
        if (!ticketing.available(agent.agencyGroupId(), agent.branchGroupId(), offer.credentialId())) {
            throw ConfirmedFlightLoader.gone();
        }
        PaymentAmounts amounts = PaymentCalculator.amounts(request.mode(), offer.pricing().sellingPrice(),
                offer.pricing().discount(), BigDecimal.ZERO, request.surchargePercent(), request.payer().bookingFrom(),
                request.payer().roundUpStatus(), request.payer().decimals());
        checkPayable(request, offer, amounts);

        LocalDateTime now = LocalDateTime.now();
        HoldBookingRows rows = rows(request, session, now);
        StartedPayment payment = save(request, rows, offer, amounts, now);
        useToken(request, payment);
        ImportPnrTicketing.Order order = new ImportPnrTicketing.Order(agent.agencyGroupId(), agent.branchGroupId(),
                offer.credentialId(), new TicketOrder(pnr, session.pricingState(), new Remarks(
                payment.booking().bookingRef(), agent.agencyCode(), agent.agencyName(), phone(agent))));
        log.info("[ImportPnrPayService][pay] agency={} pnr={} booking={} mode={}", agent.agencyCode(),
                pnr.supplierPnr(), payment.booking().bookingRef(), request.mode());
        if (request.mode().isBank()) {
            return placed(payment, engine.openBankPayment(new PendingBankPayment(ImportPnrTicketing.FLOW,
                    ticketing.payload(order), request.payer(), payment, rows.tripHashes(), BigDecimal.ZERO),
                    request.returnUrl(), request.cancelUrl()));
        }
        TicketOutcome outcome = engine.payWithWallet(request.payer(), payment, () -> ticketing.issue(order)).outcome();
        return switch (outcome.status()) {
            case BOOKED -> placed(payment, null);
            case UNKNOWN -> throw failed(BookingPaymentEngine.MSG_UNDER_PROCESS, payment);
            case FAILED -> throw failed(outcome.message() == null ? BookingPaymentEngine.MSG_ERROR : outcome.message(),
                    payment);
        };
    }

    /** Amount, currency, bank account and wallet balance, before anything is saved. */
    private void checkPayable(Request request, FlightOffer offer, PaymentAmounts amounts) {
        if (amounts.payAmount().signum() <= 0
                || !offer.price().currency().equalsIgnoreCase(request.payer().currency())) {
            log.error("[ImportPnrPayService][checkPayable] agency={} cannot pay {} {}", request.agent().agencyCode(),
                    amounts.payAmount(), offer.price().currency());
            throw new BookingFailedException(MSG_AMOUNT, null, null);
        }
        if (request.mode().isBank()) {
            if (!engine.bankAvailable(request.mode(), request.payer().currency())) {
                throw LegacyApiException.badRequest(MSG_BANK_NOT_AVAILABLE);
            }
        } else if (!wallet.canPay(request.payer(), amounts.walletAmount())) {
            throw new BookingFailedException(BookingPaymentEngine.MSG_WALLET, null, null);
        }
    }

    private HoldBookingRows rows(Request request, ImportPnrSession session, LocalDateTime now) {
        BookingAgent agent = request.agent();
        FlightOffer.Price price = session.flight().offer().price();
        String nationality = session.pnr().passengers().getFirst().nationality();
        return ImportPnrRows.build(new ImportPnrRows.Input(session, agent,
                HoldBookingRowsBuilder.orderId(agent, BookingIds.randomSuffix(now.toLocalDate())),
                HoldBookingRowsBuilder.bookingRef(agent.bookingRefPrefix(), BookingIds.randomSuffix(now.toLocalDate())),
                request.sendEmail(), exchangeRates.rate(price.currency(), "USD", null).orElse(BigDecimal.ZERO),
                exchangeRates.rate(price.currency(), price.supplierCurrency(), null).orElse(BigDecimal.ZERO),
                nationality == null ? null : countries.findCountryId(nationality).map(String::valueOf).orElse(null),
                now));
    }

    private StartedPayment save(Request request, HoldBookingRows rows, FlightOffer offer, PaymentAmounts amounts,
                                LocalDateTime now) {
        try {
            return starter.create(rows, request.agent(), offer.journeys().getFirst().segments().getFirst().departure()
                    .toLocalDate(), Timestamp.valueOf(now), offer.credentialId(), request.payer(), request.mode(),
                    amounts);
        } catch (LegacyErrorModelException e) {
            // The passengers are already booked on these flights.
            throw new BookingFailedException(e.getMessage(), null, null);
        }
    }

    /** The one request that deletes the token goes on; another one with the same PNR ends here, uncharged. */
    private void useToken(Request request, StartedPayment payment) {
        boolean first;
        try {
            first = sessions.delete(request.token());
        } catch (RuntimeException e) {
            log.error("[ImportPnrPayService][useToken] booking={}", payment.booking().bookingRef(), e);
            first = false;
        }
        if (!first) {
            engine.abandon(request.payer(), payment, "The imported PNR was already used for a booking");
            throw failed(BookingPaymentEngine.MSG_ERROR, payment);
        }
    }

    /** Only a remark on the PNR: the ticket does not wait for it. */
    private String phone(BookingAgent agent) {
        try {
            return organizations.findOrganizationPhone(agent.agencyCode()).filter(p -> !p.isBlank()).orElse(null);
        } catch (RuntimeException e) {
            log.warn("[ImportPnrPayService][phone] agency={} not read: {}", agent.agencyCode(), e.getMessage());
            return null;
        }
    }

    private static Placed placed(StartedPayment payment, BankGateway.Session session) {
        return new Placed(payment.booking().orderId(), payment.booking().bookingRef(), payment.transactionId(),
                session);
    }

    private static BookingFailedException failed(String message, StartedPayment payment) {
        return new BookingFailedException(message, payment.booking().orderId(), payment.booking().bookingRef());
    }
}

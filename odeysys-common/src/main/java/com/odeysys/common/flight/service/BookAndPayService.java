package com.odeysys.common.flight.service;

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
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Book and pay of a confirmed flight: port of legacy {@code ProcessMakePaymentPortalImpl.preProcessMakePayment} for a
 * new NDC integration booking. The order and booking rows are those of a hold ({@link HoldBookingRowsBuilder}, the same
 * legacy code); the payment is {@link BookingPaymentEngine}.
 * <p>
 * Everything that can refuse the request is checked before anything is saved. The flight token is used up right after
 * saving and before any money or supplier call, so a repeated request cannot book the offer twice.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BookAndPayService {

    static final String MSG_BOOK_NOT_ALLOWED = "Booking is not allowed for the selected flight.";
    static final String MSG_BANK_NOT_AVAILABLE = "The bank payment could not be started. Please try again later.";
    /** Legacy {@code savePaymentDetail}: no amount, or not in the agency's currency. */
    static final String MSG_AMOUNT = "There is some Error While doing Payment. Please try again later.";

    private final PassengerStepRepository stepRepository;
    private final PassengerDetailsService passengerDetails;
    private final BookingTravellerRepository travellers;
    private final ExchangeRateService exchangeRates;
    private final SystemSettingService systemSettings;
    private final FlightTokenStore tokenStore;
    private final NewBookingTicketing ticketing;
    private final PaidBookingStarter starter;
    private final WalletService wallet;
    private final BookingPaymentEngine engine;

    /**
     * @param token            the flight token the flight was loaded with, owner-checked
     * @param surchargePercent bank charge % worked out on the server, 0 for the wallet
     * @param extras           from {@link SelectedExtrasService#forBooking}
     * @param returnUrl        Credit Agricole only: checked page the bank sends the customer back to
     */
    public record Request(String token, ConfirmedFlight flight, List<PassengerInput> passengers, boolean sendEmail,
                          BookingAgent agent, PassengerDetailsService.Agent ruleAgent, Payer payer, PaymentMode mode,
                          BigDecimal surchargePercent, String returnUrl, String cancelUrl,
                          SelectedExtras extras) {
    }

    /** @param session the bank page to open, null when the wallet paid */
    public record Placed(String orderId, String bookingRef, String transactionId, BankGateway.Session session) {
    }

    public Placed bookAndPay(Request request) {
        ConfirmedFlight flight = request.flight();
        BookingAgent agent = request.agent();
        FlightOffer offer = flight.offer();
        LocalDateTime now = LocalDateTime.now();

        Map<String, AirportCountry> countries = stepRepository.airportCountries(airports(flight));
        PassengerValidator.validate(flight, request.passengers(), PassengerDetailsService.documentAllowed(
                flight.query(), countries), countries, now.toLocalDate());
        if (offer.state() == null || !passengerDetails.details(flight, request.ruleAgent()).directBookAllowed()) {
            log.warn("[BookAndPayService][bookAndPay] agency={} supplier={} booking not allowed", agent.agencyCode(),
                    offer.supplierName());
            throw LegacyApiException.conflict(MSG_BOOK_NOT_ALLOWED);
        }
        if (!ticketing.available(agent.agencyGroupId(), agent.branchGroupId(), offer.credentialId())) {
            throw ConfirmedFlightLoader.gone();
        }
        if (!request.extras().none() && !ticketing.supportsExtras(agent.agencyGroupId(), agent.branchGroupId(),
                offer.credentialId(), request.extras())) {
            throw LegacyApiException.conflict(HoldBookingService.MSG_EXTRAS_NOT_SUPPORTED);
        }
        PaymentAmounts amounts = amounts(request);
        checkPayable(request, amounts);

        String forcedEmail = systemSettings.isActionEnabled(HoldBookingService.PAX_EMAIL_ENTRY_STATUS)
                || agent.email() == null || agent.email().isEmpty() ? null : agent.email();
        HoldBookingRows rows = rows(request, forcedEmail, now);
        StartedPayment payment = save(request, rows, amounts, now);
        useToken(request, payment);

        NewBookingTicketing.Order order = new NewBookingTicketing.Order(agent.agencyGroupId(), agent.branchGroupId(),
                offer.credentialId(), new HoldConnector.HoldCall(offer.state(), flight.currentResponseIdOrConfirmed(),
                flight.currentOfferId() != null ? flight.currentOfferId() : flight.confirmedOfferId(),
                request.passengers(), forcedEmail, request.sendEmail(), agent.correlationId(),
                request.extras()));
        if (request.mode().isBank()) {
            boolean refundMarkup = PaymentCalculator.chargesAgentMarkup(request.mode(), request.payer().bookingFrom(),
                    agentMarkup(flight));
            BankGateway.Session session = engine.openBankPayment(new PendingBankPayment(NewBookingTicketing.FLOW,
                    ticketing.payload(order), request.payer(), payment, rows.tripHashes(),
                    refundMarkup ? agentMarkup(flight) : BigDecimal.ZERO), request.returnUrl(), request.cancelUrl());
            return placed(payment, session);
        }
        TicketOutcome outcome = engine.payWithWallet(request.payer(), payment, () -> ticketing.issue(order)).outcome();
        return switch (outcome.status()) {
            case BOOKED -> placed(payment, null);
            case UNKNOWN -> throw failed(BookingPaymentEngine.MSG_UNDER_PROCESS, payment);
            case FAILED -> {
                // Legacy answered 200 for a failed booking unless the supplier is a GDS; the order page shows it failed.
                if (!offer.lcc()) {
                    throw failed(outcome.message() == null ? HoldBookingService.MSG_BOOKING_FAILED
                            : outcome.message(), payment);
                }
                yield placed(payment, null);
            }
        };
    }

    private static PaymentAmounts amounts(Request request) {
        FlightOffer offer = request.flight().offer();
        FlightOffer.Pricing pricing = offer.pricing();
        BigDecimal sellingPrice = (pricing == null ? offer.price().total() : pricing.sellingPrice())
                .add(request.extras().total(request.flight().query()));
        return PaymentCalculator.amounts(request.mode(), sellingPrice,
                pricing == null ? BigDecimal.ZERO : pricing.discount(),
                agentMarkup(request.flight()), request.surchargePercent(), request.payer().bookingFrom(),
                request.payer().roundUpStatus(), request.payer().decimals());
    }

    /** Amount, currency, bank account and wallet balance, before anything is saved. */
    private void checkPayable(Request request, PaymentAmounts amounts) {
        String currency = request.flight().offer().price().currency();
        if (amounts.payAmount().signum() <= 0 || currency == null
                || !currency.equalsIgnoreCase(request.payer().currency())) {
            log.error("[BookAndPayService][checkPayable] agency={} cannot pay {} {}", request.agent().agencyCode(),
                    amounts.payAmount(), currency);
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

    private HoldBookingRows rows(Request request, String forcedEmail, LocalDateTime now) {
        BookingAgent agent = request.agent();
        FlightOffer.Price price = request.flight().offer().price();
        String nationality = request.passengers().getFirst().nationality();
        return HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(request.flight(), request.passengers(),
                forcedEmail, agent,
                HoldBookingRowsBuilder.orderId(agent, HoldBookingService.randomSuffix(now.toLocalDate())),
                HoldBookingRowsBuilder.bookingRef(agent.bookingRefPrefix(),
                        HoldBookingService.randomSuffix(now.toLocalDate())),
                request.sendEmail(),
                exchangeRates.rate(price.currency(), "USD", null).orElse(BigDecimal.ZERO),
                exchangeRates.rate(price.currency(), price.supplierCurrency(), null).orElse(BigDecimal.ZERO),
                nationality == null ? null : travellers.findCountryId(nationality).map(String::valueOf).orElse(null),
                now, request.extras()));
    }

    private StartedPayment save(Request request, HoldBookingRows rows, PaymentAmounts amounts, LocalDateTime now) {
        FlightOffer offer = request.flight().offer();
        try {
            return starter.create(rows, request.agent(), offer.journeys().getFirst().segments().getFirst().departure()
                            .toLocalDate(), Timestamp.valueOf(now), offer.credentialId(), request.payer(),
                    request.mode(), amounts);
        } catch (LegacyErrorModelException e) {
            // Already booked: book and pay answered it as a BookingException, unlike the hold.
            throw new BookingFailedException(e.getMessage(), null, null);
        }
    }

    /** The one request that deletes the token goes on; another request with the same offer ends here, uncharged. */
    private void useToken(Request request, StartedPayment payment) {
        boolean first;
        try {
            first = tokenStore.delete(request.token(), request.agent().agencyCode(), request.agent().userId());
        } catch (RuntimeException e) {
            log.error("[BookAndPayService][useToken] booking={}", payment.booking().bookingRef(), e);
            first = false;
        }
        if (!first) {
            engine.abandon(request.payer(), payment, "The selected flight was already used for a booking");
            throw failed(BookingPaymentEngine.MSG_ERROR, payment);
        }
    }

    private static Placed placed(StartedPayment payment, BankGateway.Session session) {
        return new Placed(payment.booking().orderId(), payment.booking().bookingRef(), payment.transactionId(),
                session);
    }

    private static BookingFailedException failed(String message, StartedPayment payment) {
        return new BookingFailedException(message, payment.booking().orderId(), payment.booking().bookingRef());
    }

    private static BigDecimal agentMarkup(ConfirmedFlight flight) {
        return flight.agentMarkup() == null ? BigDecimal.ZERO : flight.agentMarkup();
    }

    private static Set<String> airports(ConfirmedFlight flight) {
        return flight.query().legs().stream().flatMap(leg -> Stream.of(leg.origin(), leg.destination()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
    }
}

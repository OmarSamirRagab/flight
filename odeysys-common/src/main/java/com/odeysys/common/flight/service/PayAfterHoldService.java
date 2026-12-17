package com.odeysys.common.flight.service;

import com.odeysys.common.bookingpayment.client.BankGateway;
import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.Payer;
import com.odeysys.common.bookingpayment.model.PaymentAmounts;
import com.odeysys.common.bookingpayment.model.PaymentMode;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.bookingpayment.model.StartedPayment;
import com.odeysys.common.bookingpayment.service.BookingPaymentEngine;
import com.odeysys.common.bookingpayment.service.PaymentCalculator;
import com.odeysys.common.bookingpayment.service.WalletService;
import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.client.PayAfterHoldConnector;
import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.HeldBookingRepository;
import com.odeysys.common.flight.repository.HeldBookingRepository.Book;
import com.odeysys.common.flight.repository.PayAfterHoldQuoteStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Pay after hold of an NDC integration booking: port of legacy {@code PayAfterHoldCallerPortal} /
 * {@code PayAfterHoldFareConfirmHelper} and the "book and hold ticketing" path of {@code ProcessMakePaymentPortalImpl}.
 * <p>
 * {@link #quote}: the held booking is rebuilt from its rows and priced again by the pricing stage (legacy rule engine),
 * the new price kept on the server under a token. {@link #pay}: the price of that token is charged and the supplier
 * tickets the hold ({@code BookAfterHold}) through {@link BookingPaymentEngine}. The amount is always the server's;
 * when it changed since the hold, the booking's prices are updated before paying (legacy
 * {@code updateBookingFareRecords}).
 * <p>
 * Not ported: suppliers that legacy re-confirmed with the supplier before paying (NDCWT, AegeanUAE, AirSialNDC,
 * NDCGal: {@code isFareConfirmBeforePayAfterHoldAllowed}) and the direct GDS/LCC connectors: both answer 409.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayAfterHoldService implements BankTicketing {

    public static final String FLOW = "PAY_AFTER_HOLD";
    /** Legacy {@code BookingValidationStatus.DUPLICATE_BOOK_AFTER_HOLD}. */
    public static final String MSG_ALREADY_PAID =
            "This booking has already been paid. Duplicate Pay after Hold requests are not allowed.";
    /** Legacy {@code Constants.TICKETING_TIME_EXCEEDED}. */
    public static final String MSG_TICKETING_TIME = "Ticketing Time window Exceeded";
    /** Legacy {@code Constants.NOT_VALID_PCC}. */
    public static final String MSG_NOT_VALID_PCC = "Not Valid PCC";
    public static final String MSG_NOT_SUPPORTED = "Pay after hold is not supported for this booking.";
    static final int ON_HOLD = 3;
    /** Legacy {@code SupplierSettingEnum.isFareConfirmBeforePayAfterHoldAllowed} among the NDC integration suppliers. */
    static final Set<String> FARE_CONFIRM_FIRST = Set.of("NDCWT", "AegeanUAE", "AirSialNDC", "NDCGal");

    private final HeldBookingRepository repository;
    private final SupplierAccountRepository accounts;
    private final List<PayAfterHoldConnector> connectors;
    private final NdcSupplierCatalog catalog;
    private final OfferPricer pricer;
    private final PayAfterHoldQuoteStore quotes;
    private final PayAfterHoldStarter starter;
    private final WalletService wallet;
    private final BookingPaymentEngine engine;
    private final JsonMapper jsonMapper;
    private final Clock clock = Clock.systemDefaultZone();

    /** The held booking before and after the new pricing. @param extras what its saved extras cost */
    public record Quote(Book book, TripType tripType, FlightOffer stored, FlightOffer repriced, String token,
                        BigDecimal extras) {
    }

    /** @param session the bank page to open, null when the wallet paid */
    public record Paid(String orderId, String bookingRef, String transactionId, BankGateway.Session session) {
    }

    /** What the supplier is asked, kept with a bank payment until the customer comes back. */
    public record Order(int agencyGroupId, int branchGroupId, int credentialId, PayAfterHoldConnector.Call call) {
    }

    /**
     * {@code POST /v2/bookingDetails2/fare-confirm-for-pay-after-hold}.
     *
     * @throws LegacyErrorModelException 401 the booking is not the agency's
     */
    public Quote quote(FlightSearchService.Searcher searcher, long flightBookId) {
        Book book = ownBook(searcher, flightBookId);
        return quoteBook(searcher, book, book.agentMarkup(), () -> LegacyApiException.conflict(MSG_NOT_VALID_PCC));
    }

    /**
     * Prices a held booking for {@code searcher}'s agency without checking that it owns it: for a caller that checked
     * its right to the booking otherwise (transfer PNR).
     *
     * @param agentMarkup the agent's markup the payment will carry
     * @param noAccount   thrown when the agency has no account for the booking's credential
     */
    public Quote quoteBook(FlightSearchService.Searcher searcher, Book book, BigDecimal agentMarkup,
                           java.util.function.Supplier<RuntimeException> noAccount) {
        checkPayable(book, () -> LegacyApiException.conflict(MSG_ALREADY_PAID));
        SupplierAccount account = account(searcher.agencyGroupId(), searcher.branchGroupId(), book)
                .orElseThrow(noAccount);
        HeldOfferBuilder.Held held = held(book, account);
        List<FlightOffer> priced = pricer.price(List.of(held.offer()), FareConfirmationService.pricingContext(
                searcher, held.query(), account, LocalDate.now(clock)));
        if (priced.isEmpty()) {
            log.warn("[PayAfterHoldService][quote] booking={} dropped by pricing", book.bookingRef());
            throw ConfirmedFlightLoader.gone();
        }
        FlightOffer repriced = priced.getFirst();
        String token = quotes.save(new PayAfterHoldQuoteStore.Quote(searcher.userId(), searcher.agencyCode(),
                book.id(), repriced, agentMarkup));
        log.info("[PayAfterHoldService][quote] booking={} stored {} now {}", book.bookingRef(),
                held.offer().pricing().sellingPrice(), repriced.pricing().sellingPrice());
        return new Quote(book, held.tripType(), held.offer(), repriced, token,
                repository.findExtrasTotal(book.id()));
    }

    /**
     * {@code POST /v2/bookingDetails2/pay-after-hold} with the token of {@link #quote}.
     *
     * @param surchargePercent bank charge % worked out on the server, 0 for the wallet
     */
    public Paid pay(FlightSearchService.Searcher searcher, Payer payer, String token, long flightBookId,
                    PaymentMode mode, BigDecimal surchargePercent, String returnUrl, String cancelUrl) {
        PayAfterHoldQuoteStore.Quote quote = ownQuote(searcher, token, flightBookId);
        Book book = ownBook(searcher, flightBookId);
        return payBook(searcher, payer, token, quote, book, mode, surchargePercent, returnUrl, cancelUrl, starter::start);
    }

    /** The payment rows of a held booking, written before anything is charged; in one transaction. */
    @FunctionalInterface
    public interface Start {
        StartedPayment start(Payer payer, Book book, FlightOffer offer, BigDecimal agentMarkup, PaymentMode mode,
                             PaymentAmounts amounts, BigDecimal extras);
    }

    /**
     * Pays a held booking the caller quoted with {@link #quoteBook}, without checking that its agency owns it: for a
     * caller that checked its right to the booking otherwise, and starts the payment with its own {@code start}.
     */
    public Paid payQuoted(FlightSearchService.Searcher searcher, Payer payer, String token, long flightBookId,
                          PaymentMode mode, BigDecimal surchargePercent, String returnUrl, String cancelUrl,
                          Start start) {
        PayAfterHoldQuoteStore.Quote quote = ownQuote(searcher, token, flightBookId);
        Book book = repository.findBook(flightBookId).orElseThrow(LegacyErrorModelException::unauthorized);
        return payBook(searcher, payer, token, quote, book, mode, surchargePercent, returnUrl, cancelUrl, start);
    }

    private PayAfterHoldQuoteStore.Quote ownQuote(FlightSearchService.Searcher searcher, String token,
                                                  long flightBookId) {
        PayAfterHoldQuoteStore.Quote quote = quotes.find(token, searcher.agencyCode(), searcher.userId())
                .orElseThrow(ConfirmedFlightLoader::gone);
        if (quote.flightBookId() != flightBookId) {
            throw LegacyErrorModelException.unauthorized();
        }
        return quote;
    }

    private Paid payBook(FlightSearchService.Searcher searcher, Payer payer, String token,
                         PayAfterHoldQuoteStore.Quote quote, Book book, PaymentMode mode, BigDecimal surchargePercent,
                         String returnUrl, String cancelUrl, Start start) {
        checkPayable(book, () -> new BookingFailedException(MSG_ALREADY_PAID, book.orderId(), book.bookingRef()));
        SupplierAccount account = account(searcher.agencyGroupId(), searcher.branchGroupId(), book)
                .orElseThrow(() -> LegacyApiException.conflict(MSG_NOT_VALID_PCC));
        FlightOffer offer = quote.offer();
        FlightOffer.Pricing pricing = offer.pricing();
        BigDecimal extras = repository.findExtrasTotal(book.id());
        PaymentAmounts amounts = PaymentCalculator.amounts(mode, pricing.sellingPrice().add(extras), pricing.discount(),
                quote.agentMarkup(), surchargePercent, payer.bookingFrom(), payer.roundUpStatus(), payer.decimals());
        if (amounts.payAmount().signum() <= 0 || !payer.currency().equalsIgnoreCase(book.currency())) {
            throw new BookingFailedException(BookAndPayService.MSG_AMOUNT, null, null);
        }
        if (mode.isBank()) {
            if (!engine.bankAvailable(mode, payer.currency())) {
                throw LegacyApiException.badRequest(BookAndPayService.MSG_BANK_NOT_AVAILABLE);
            }
        } else if (!wallet.canPay(payer, amounts.walletAmount())) {
            throw new BookingFailedException(BookingPaymentEngine.MSG_WALLET, null, null);
        }
        if (!quotes.use(token, searcher.agencyCode(), searcher.userId())) {
            throw new BookingFailedException(BookingPaymentEngine.MSG_ERROR, book.orderId(), book.bookingRef());
        }
        StartedPayment payment = start.start(payer, book, offer, quote.agentMarkup(), mode, amounts, extras);
        Order order = new Order(searcher.agencyGroupId(), searcher.branchGroupId(), account.credentialId(),
                call(book, searcher.correlationId()));
        if (mode.isBank()) {
            boolean refundMarkup = PaymentCalculator.chargesAgentMarkup(mode, payer.bookingFrom(),
                    quote.agentMarkup());
            BankGateway.Session session = engine.openBankPayment(new PendingBankPayment(FLOW,
                    jsonMapper.writeValueAsString(order), payer, payment, List.of(),
                    refundMarkup ? quote.agentMarkup() : BigDecimal.ZERO), returnUrl, cancelUrl);
            return new Paid(book.orderId(), book.bookingRef(), payment.transactionId(), session);
        }
        TicketOutcome outcome = engine.payWithWallet(payer, payment, () -> issue(order)).outcome();
        return switch (outcome.status()) {
            case BOOKED -> new Paid(book.orderId(), book.bookingRef(), payment.transactionId(), null);
            case UNKNOWN -> throw new BookingFailedException(BookingPaymentEngine.MSG_UNDER_PROCESS, book.orderId(),
                    book.bookingRef());
            case FAILED -> throw new BookingFailedException(outcome.message() == null
                    ? HoldBookingService.MSG_BOOKING_FAILED : outcome.message(), book.orderId(), book.bookingRef());
        };
    }

    @Override
    public String flow() {
        return FLOW;
    }

    @Override
    public TicketOutcome issue(PendingBankPayment pending) {
        return issue(jsonMapper.readValue(pending.payload(), Order.class));
    }

    TicketOutcome issue(Order order) {
        return accounts.findSearchAccounts(order.agencyGroupId(), order.branchGroupId()).stream()
                .filter(a -> a.credentialId() == order.credentialId()).findFirst()
                .flatMap(account -> connectors.stream().filter(c -> c.supports(account)).findFirst()
                        .map(connector -> connector.pay(account, order.call())))
                .orElseGet(() -> TicketOutcome.failed("ERR", "The supplier account is no longer available"));
    }

    private PayAfterHoldConnector.Call call(Book book, String correlationId) {
        List<HeldBookingRepository.Passenger> passengers = repository.findPassengers(book.id());
        HeldBookingRepository.Segment first = repository.findSegments(book.id()).getFirst();
        String lead = passengers.stream().filter(HeldBookingRepository.Passenger::lead).findFirst()
                .or(() -> passengers.stream().findFirst()).map(HeldBookingRepository.Passenger::lastName).orElse(null);
        String token = notBlank(book.responseOrderId()) ? book.responseOrderId() : book.ndcResponseId();
        return new PayAfterHoldConnector.Call(first.airlinePnr(), first.spPnr(), token, lead,
                book.emailNotification(), passengers.stream().map(p -> new PayAfterHoldConnector.Passenger(p.no(),
                p.firstName(), p.lastName())).toList(), correlationId);
    }

    private Book ownBook(FlightSearchService.Searcher searcher, long flightBookId) {
        Book book = repository.findBook(flightBookId).orElse(null);
        if (book == null || searcher.agencyCode() == null || !searcher.agencyCode().equals(book.orderAgency())) {
            log.warn("[PayAfterHoldService][ownBook] agency={} asked for flight {}", searcher.agencyCode(),
                    flightBookId);
            throw LegacyErrorModelException.unauthorized();
        }
        return book;
    }

    /** On hold, within its last ticketing date, and through a supplier the port can ticket. */
    private void checkPayable(Book book, java.util.function.Supplier<RuntimeException> notOnHold) {
        if (book.status() != ON_HOLD) {
            throw notOnHold.get();
        }
        if (book.lastTicketingDate() != null && !LocalDateTime.now(clock).isBefore(book.lastTicketingDate())) {
            throw LegacyApiException.conflict(MSG_TICKETING_TIME);
        }
        if (!supports(book.supplierName())) {
            log.warn("[PayAfterHoldService][checkPayable] booking={} supplier {} not supported", book.bookingRef(),
                    book.supplierName());
            throw LegacyApiException.conflict(MSG_NOT_SUPPORTED);
        }
    }

    /** The supplier credential a held booking is ticketed with. */
    public static int credentialId(Book book) {
        return HeldOfferBuilder.credentialId(book);
    }

    /** Whether a held booking of this supplier can be paid here: NDC integration, without a fare check first. */
    public boolean supports(String supplierName) {
        return supplierName != null && catalog.find(supplierName).isPresent()
                && !FARE_CONFIRM_FIRST.contains(supplierName);
    }

    private Optional<SupplierAccount> account(int agencyGroupId, int branchGroupId, Book book) {
        int credentialId = HeldOfferBuilder.credentialId(book);
        return accounts.findSearchAccounts(agencyGroupId, branchGroupId).stream()
                .filter(a -> a.credentialId() == credentialId
                        && connectors.stream().anyMatch(c -> c.supports(a)))
                .findFirst();
    }

    private HeldOfferBuilder.Held held(Book book, SupplierAccount account) {
        NdcSupplierCatalog.NdcSupplier supplier = catalog.find(book.supplierName()).orElseThrow();
        return HeldOfferBuilder.build(book, repository.findSegments(book.id()), repository.findLegs(book.id()),
                repository.findPassengers(book.id()), new SupplierOfferState("ndc", supplier.serviceSupplier(),
                        supplier.market(), null, null, List.of()));
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}

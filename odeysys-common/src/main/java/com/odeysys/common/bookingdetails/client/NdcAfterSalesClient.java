package com.odeysys.common.bookingdetails.client;

import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Context;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Message;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Money;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Penalty;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Target;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.TargetResult;
import com.odeysys.common.bookingdetails.client.NdcAfterSalesApi.Ticket;
import com.odeysys.common.bookingdetails.client.QuoteAnswer.PassengerQuote;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.service.SupplierAfterSales;
import com.odeysys.common.flight.client.ndc.NdcIntegrationClient;
import com.odeysys.common.flight.client.ndc.NdcIntegrationClient.Endpoint;
import com.odeysys.common.flight.client.ndc.NdcIntegrationClient.NdcCallException;
import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.client.ndc.NdcSupplierCatalog.NdcSupplier;
import com.odeysys.common.flight.model.SupplierAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Voids, refund quotes and refunds through the NDC integration service: port of ttesb-tt
 * {@code NDCCancelBookingOperation}, {@code NDCRefundQuoteOperation} and {@code NDCRefundOperation}.
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class NdcAfterSalesClient implements AfterSalesClient {

    static final String VOID_PATH = "/api/FlightBooking/Void";
    static final String RETRIEVE_PATH = "/api/v2/FlightBooking/Retrieve";
    static final String QUOTE_PATH = "/api/v2/refund/quota";
    static final String REFUND_PATH = "/api/v2/refund";

    static final String NOT_REFUNDABLE = "The booking is not refundable through the supplier.";
    static final String PARTIAL_NOT_SUPPORTED =
            "This supplier refunds only the whole booking; select all passengers.";
    static final String INVALID_TOKEN = "Invalid refund token, quote the booking again before refunding.";
    private static final String NO_ANSWER = "The supplier did not answer. Please try again later.";
    static final String NOT_CONFIGURED = "The supplier credential of this booking has no service address.";
    private static final String UNCLASSIFIED_ERROR = "NDC-INT-UNC-Z9999";
    private static final String REFUND = "REFUND";
    /** Their credentials selector is the credential's PCC. */
    private static final Set<String> PCC_SUPPLIERS = Set.of("NDCsbr", "TravelportNdc", "AmadeusNDC", "AmadeusUAENDC",
            "AmadeusKSANDC", "AmdNDC", "NDCGal");

    private final NdcSupplierCatalog catalog;
    private final NdcIntegrationClient client;
    private final JsonMapper jsonMapper;

    @Override
    public boolean refunds(String supplierName) {
        return catalog.find(supplierName).isPresent();
    }

    public boolean voids(String supplierName) {
        return catalog.find(supplierName).isPresent();
    }

    // ---------------------------------------------------------------- void

    /** Sent once: an {@link SupplierAnswer.Unknown} answer must be recorded, not repeated. */
    public SupplierAnswer voidTickets(SupplierAccount account, RefundBooking booking, List<Integer> passengerNos,
                                      String correlationId) {
        List<Ticket> tickets = booking.tickets().stream()
                .filter(t -> passengerNos.contains(t.passengerNo()) && t.hasNumber())
                .map(t -> new Ticket("None", t.ticketNo(), t.carrierCode())).distinct().toList();
        if (tickets.isEmpty()) {
            return new SupplierAnswer.Refused("The selected passengers have no ticket number.");
        }
        if (account.credential("NDC_URL").isEmpty()) {
            return new SupplierAnswer.Refused(NOT_CONFIGURED);
        }
        NdcSupplier supplier = supplier(booking);
        NdcAfterSalesApi.VoidRequest request = new NdcAfterSalesApi.VoidRequest(supplier.serviceSupplier(),
                selector(account, supplier), emptyIfNull(booking.airlinePnr()), emptyIfNull(booking.supplierPnr()),
                booking.money().supplierOrderId(), tickets, emptyIfNull(booking.leadLastName()));
        NdcAfterSalesApi.VoidResponse response;
        try {
            response = client.post(endpoint(account, ACTION_TIMEOUT_MS), VOID_PATH, request,
                    NdcAfterSalesApi.VoidResponse.class, correlationId);
        } catch (NdcCallException e) {
            return failure(e);
        } catch (JacksonException e) {
            return new SupplierAnswer.Unknown("Unreadable void answer");
        }
        List<String> voided = nonNull(response.voidedTickets()).map(Ticket::ticketNumber)
                .filter(n -> n != null && !n.isBlank()).toList();
        if (!voided.isEmpty()) {
            return new SupplierAnswer.Voided(voided);
        }
        // Voided without saying which tickets, or no answer to the question.
        return Boolean.FALSE.equals(response.voided()) ? new SupplierAnswer.Refused(null)
                : new SupplierAnswer.Unknown("The supplier answered voided=" + response.voided() + " without tickets");
    }

    // ---------------------------------------------------------------- quote

    @Override
    public QuoteAnswer quote(SupplierAccount account, RefundBooking booking, List<Integer> passengerNos,
                             String correlationId) {
        boolean partial = booking.isPartial(passengerNos);
        NdcSupplier supplier = supplier(booking);
        Endpoint endpoint = endpoint(account, account.readTimeoutMs());
        Map<String, Integer> passengerByPaxId = new HashMap<>();
        List<Target> targets = new ArrayList<>();
        try {
            if (SupplierAfterSales.partialRefund(supplier.supplierName())) {
                Map<String, Ticket> supplierTickets = retrieveTickets(endpoint, account, supplier, booking,
                        correlationId);
                for (Integer passengerNo : passengerNos) {
                    Map.Entry<String, Ticket> match = match(booking, passengerNo, supplierTickets);
                    targets.add(new Target(match.getKey(), match.getValue().ticketNumber().trim()));
                    passengerByPaxId.put(match.getKey().toLowerCase(Locale.ROOT), passengerNo);
                }
            } else if (partial) {
                return QuoteAnswer.failed(200, PARTIAL_NOT_SUPPORTED);
            }
            NdcAfterSalesApi.QuoteResponse response = client.post(endpoint, QUOTE_PATH,
                    new NdcAfterSalesApi.QuoteRequest(supplier.serviceSupplier(), selector(account, supplier),
                            emptyIfNull(booking.airlinePnr()), emptyIfNull(booking.supplierPnr()),
                            booking.money().supplierOrderId(), booking.leadLastName(), targets),
                    NdcAfterSalesApi.QuoteResponse.class, correlationId);
            return toQuote(response, supplier, partial, passengerByPaxId);
        } catch (NoTargetException e) {
            return QuoteAnswer.failed(200, e.getMessage());
        } catch (NdcCallException e) {
            log.warn("[NdcAfterSalesClient][quote] booking={} {}", booking.bookingRef(), e.getMessage());
            return QuoteAnswer.failed(200, Objects.requireNonNullElse(errorMessage(e), NO_ANSWER));
        } catch (JacksonException e) {
            log.warn("[NdcAfterSalesClient][quote] booking={} unreadable answer", booking.bookingRef(), e);
            return QuoteAnswer.failed(200, NO_ANSWER);
        }
    }

    /** The passengers cannot be named to the supplier. */
    private static final class NoTargetException extends RuntimeException {
        private NoTargetException(String message) {
            super(message);
        }
    }

    /** The supplier names passengers by its own ids, which are only in its order. */
    private Map<String, Ticket> retrieveTickets(Endpoint endpoint, SupplierAccount account, NdcSupplier supplier,
                                                RefundBooking booking, String correlationId) {
        Map<String, Ticket> tickets;
        try {
            tickets = client.post(endpoint, RETRIEVE_PATH, new NdcAfterSalesApi.RetrieveRequest(
                            supplier.serviceSupplier(), selector(account, supplier), emptyIfNull(booking.airlinePnr()),
                            emptyIfNull(booking.supplierPnr()), booking.money().supplierOrderId()),
                    NdcAfterSalesApi.RetrieveResponse.class, correlationId).tickets();
        } catch (NdcCallException e) {
            throw new NoTargetException("Unable to retrieve the supplier booking: "
                    + Objects.requireNonNullElse(errorMessage(e), NO_ANSWER));
        }
        if (tickets == null || tickets.isEmpty()) {
            throw new NoTargetException("The supplier booking returned no tickets to refund.");
        }
        return tickets;
    }

    private static Map.Entry<String, Ticket> match(RefundBooking booking, int passengerNo,
                                                   Map<String, Ticket> supplierTickets) {
        String number = booking.ticketNumbers(passengerNo).stream().findFirst().orElseThrow(() ->
                new NoTargetException("Passenger number " + passengerNo
                        + " has no ticket number to match on the supplier booking."));
        return supplierTickets.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue().ticketNumber() != null
                        && digits(e.getValue().ticketNumber()).equals(digits(number)))
                .findFirst().orElseThrow(() -> new NoTargetException("Ticket number " + number
                        + " was not found on the supplier booking (" + supplierTickets.size() + " tickets)."));
    }

    private static QuoteAnswer toQuote(NdcAfterSalesApi.QuoteResponse quote, NdcSupplier supplier, boolean partial,
                                       Map<String, Integer> passengerByPaxId) {
        if (!quote.refundable() || quote.refundToken() == null || quote.refundToken().isBlank()) {
            String messages = join(quote.messages());
            return QuoteAnswer.failed(200, messages.isEmpty() ? NOT_REFUNDABLE : messages);
        }
        BigDecimal refund = amount(quote.totalRefund());
        BigDecimal original = original(quote.totalBaseAmount(), quote.totalRefundableTax(),
                quote.totalNonRefundableTax(), refund);
        BigDecimal penalty = penalty(quote.penalties(), original, refund);
        List<PassengerQuote> passengers = nonNull(quote.refundTargets())
                .map(t -> passengerQuote(t, passengerByPaxId))
                .filter(p -> p.passengerNo() != 0 || p.ticketNumber() != null && !p.ticketNumber().isBlank()).toList();
        NdcRefundToken token = new NdcRefundToken(quote.refundToken(), refund, penalty,
                currency(quote.totalRefund(), quote.totalBaseAmount(), quote.totalRefundableTax(),
                        quote.totalNonRefundableTax()), partial);
        return new QuoteAnswer(supplier.serviceSupplier(), REFUND, token.encode(), original, refund, penalty,
                passengers, quote.quoteExpiresAt(), null, 200);
    }

    private static PassengerQuote passengerQuote(TargetResult target, Map<String, Integer> passengerByPaxId) {
        BigDecimal refund = amount(target.totalRefund());
        BigDecimal original = original(target.totalBaseAmount(), target.totalRefundableTax(),
                target.totalNonRefundableTax(), refund);
        return new PassengerQuote(target.paxId() == null ? 0
                : passengerByPaxId.getOrDefault(target.paxId().toLowerCase(Locale.ROOT), 0), target.ticketNumber(), original,
                refund, penalty(target.penalties(), original, refund));
    }

    // ---------------------------------------------------------------- refund

    @Override
    public SupplierAnswer refund(SupplierAccount account, RefundBooking booking, String refundToken,
                                 String correlationId) {
        Optional<NdcRefundToken> decoded = NdcRefundToken.decode(refundToken);
        if (decoded.isEmpty()) {
            return new SupplierAnswer.Refused(INVALID_TOKEN);
        }
        if (account.credential("NDC_URL").isEmpty()) {
            return new SupplierAnswer.Refused(NOT_CONFIGURED);
        }
        NdcRefundToken token = decoded.get();
        NdcSupplier supplier = supplier(booking);
        NdcAfterSalesApi.RefundResponse response;
        try {
            response = client.post(endpoint(account, ACTION_TIMEOUT_MS), REFUND_PATH,
                    new NdcAfterSalesApi.RefundRequest(supplier.serviceSupplier(), selector(account, supplier),
                            emptyIfNull(booking.airlinePnr()), emptyIfNull(booking.supplierPnr()), token.refundToken(),
                            new Money(token.amount(), token.currency())),
                    NdcAfterSalesApi.RefundResponse.class, correlationId);
        } catch (NdcCallException e) {
            return failure(e);
        } catch (JacksonException e) {
            return new SupplierAnswer.Unknown("Unreadable refund answer");
        }
        String status = response.cancellationStatus();
        String messages = join(response.messages());
        String told = "Supplier refund status: " + status + (messages.isEmpty() ? "" : " - " + messages);
        return switch (status == null ? "" : status.toLowerCase(Locale.ROOT)) {
            // The service commits only when the supplier's amount is still the quoted one.
            case "cancelled", "partiallycancelled" -> new SupplierAnswer.Refunded(token.amount(),
                    token.penalty() == null ? BigDecimal.ZERO : token.penalty(), true);
            case "failed", "noncancel" -> new SupplierAnswer.Refused(told);
            default -> new SupplierAnswer.Unknown(told);
        };
    }

    // ---------------------------------------------------------------- shared

    private NdcSupplier supplier(RefundBooking booking) {
        return catalog.find(booking.book().supplierName()).orElseThrow();
    }

    private static String selector(SupplierAccount account, NdcSupplier supplier) {
        return PCC_SUPPLIERS.contains(supplier.supplierName())
                ? account.credential("PCC_NAME").orElse(supplier.market()) : supplier.market();
    }

    private static Endpoint endpoint(SupplierAccount account, int readTimeoutMs) {
        return new Endpoint(account.credential("NDC_URL").orElse(""), account.credential("X_API_KEY").orElse(""),
                account.credential("CLIENT_ID").orElse(""), account.connectTimeoutMs(), readTimeoutMs);
    }

    private SupplierAnswer failure(NdcCallException e) {
        if (e.status() >= 200 && e.status() < 300) {
            return new SupplierAnswer.Unknown("Empty answer");
        }
        Optional<NdcAfterSalesApi.Error> error = error(e);
        boolean named = error.map(NdcAfterSalesApi.Error::errorCode)
                .filter(code -> !code.isBlank() && !UNCLASSIFIED_ERROR.equals(code)).isPresent();
        return CallFailure.classify(e.status(), named, error.map(NdcAfterSalesClient::message).orElse(null),
                e.getCause());
    }

    private Optional<NdcAfterSalesApi.Error> error(NdcCallException e) {
        if (e.body() == null || e.body().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(jsonMapper.readValue(e.body(), NdcAfterSalesApi.Error.class));
        } catch (JacksonException unreadable) {
            return Optional.empty();
        }
    }

    private String errorMessage(NdcCallException e) {
        return error(e).map(NdcAfterSalesClient::message).orElse(null);
    }

    /** Legacy {@code getErrorMessagesCombined}: the context of an unclassified or unexplained error. */
    private static String message(NdcAfterSalesApi.Error error) {
        boolean unexplained = UNCLASSIFIED_ERROR.equals(error.errorCode()) || error.errorMessage() == null
                || Objects.equals(error.errorCode(), error.errorMessage());
        String context = nonNull(error.context()).map(Context::value).filter(v -> v != null && !v.isBlank())
                .findFirst().orElse(null);
        return unexplained && context != null ? context : error.errorMessage();
    }

    private static BigDecimal amount(Money money) {
        return money == null || money.amount() == null ? BigDecimal.ZERO : money.amount();
    }

    /** Base fare and taxes; the refund when the supplier states none. */
    private static BigDecimal original(Money base, Money refundableTax, Money nonRefundableTax, BigDecimal refund) {
        BigDecimal original = amount(base).add(amount(refundableTax)).add(amount(nonRefundableTax));
        return original.signum() > 0 ? original : refund;
    }

    /** The penalty the supplier states, else what it keeps. */
    private static BigDecimal penalty(List<Penalty> penalties, BigDecimal original, BigDecimal refund) {
        List<Money> stated = nonNull(penalties).map(Penalty::amount).filter(Objects::nonNull).toList();
        return stated.isEmpty() ? original.subtract(refund).max(BigDecimal.ZERO)
                : stated.stream().map(NdcAfterSalesClient::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static String currency(Money... amounts) {
        for (Money money : amounts) {
            if (money != null && money.currency() != null && !money.currency().isBlank()) {
                return money.currency();
            }
        }
        return null;
    }

    private static String join(List<Message> messages) {
        return nonNull(messages).map(Message::message).filter(m -> m != null && !m.isBlank())
                .collect(Collectors.joining(" | "));
    }

    private static <T> Stream<T> nonNull(List<T> list) {
        return list == null ? Stream.empty() : list.stream().filter(Objects::nonNull);
    }

    private static String digits(String ticketNumber) {
        return ticketNumber.replaceAll("[\\s-]", "");
    }

    private static String emptyIfNull(String value) {
        return value == null ? "" : value;
    }
}

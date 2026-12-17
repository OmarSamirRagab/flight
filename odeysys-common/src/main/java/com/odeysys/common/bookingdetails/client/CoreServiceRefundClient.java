package com.odeysys.common.bookingdetails.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.odeysys.common.bookingdetails.client.QuoteAnswer.PassengerQuote;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.flight.model.SupplierAccount;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Refund quotes and refunds through the internal core-services (legacy "order service"): port of ttesb-tt
 * {@code OrderServiceQuoteOperation} and {@code OrderServiceCancelAndRefundOperation}. It comes before the NDC
 * integration service, which also knows most of these suppliers.
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class CoreServiceRefundClient implements AfterSalesClient {

    static final String QUOTE_PATH = "api/v1/refunds/quote";
    static final String REFUND_PATH = "api/v1/refunds/execute";
    private static final String NO_ANSWER = "The supplier did not answer. Please try again later.";

    /** Legacy {@code OrderServiceProviderMapper}: the service's provider by exact database supplier name. */
    private static final Map<String, String> PROVIDERS = providers();

    private final JsonMapper jsonMapper;

    private static Map<String, String> providers() {
        Map<String, String> providers = new HashMap<>(Map.of("TravelportNdc", "TRAVELPORT_NDC",
                "Galileo", "TRAVELPORT_GDS", "NDCsbr", "SABRE_NDC", "Sabre", "SABRE_ATPCO",
                "RiyadhAirKSA", "RIYADH_AIR"));
        List.of("AirSMCairo", "AirSMCairoUSA", "AirSMCairoUAE", "AirSMCairoKSA", "AirCairoKWI")
                .forEach(s -> providers.put(s, "TPC_AIRCAIRO"));
        List.of("EgyptAirEgy", "EgyptAirUAE", "EgyptAirKSA", "EgyptAirUSA", "EgyptAirKWI")
                .forEach(s -> providers.put(s, "TPC_EGYPTAIR"));
        List.of("GulfAirEgy", "GulfAirUAE", "GulfAirKSA", "GulfAirUSA", "GulfAirKWI")
                .forEach(s -> providers.put(s, "TPC_GULFAIR"));
        List.of("TurkishAirlines", "TurkishAirlinesUAE", "TurkishAirlinesKSA", "TurkishAirlinesUSA",
                "TurkishAirlinesKWI").forEach(s -> providers.put(s, "TK_CONNECT"));
        return Map.copyOf(providers);
    }

    record QuotePassenger(Integer number, List<String> ticketNumbers) {}

    record QuoteRequest(String providerId, String recordLocator, String providerOrderId, String credential,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) String passengerLastName,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Integer> passengerNo,
                        List<QuotePassenger> passengers) {}

    record RefundRequest(String recordLocator, String refundToken, String providerOrderId, String credential,
                         @JsonInclude(JsonInclude.Include.NON_EMPTY) String passengerLastName) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Amount(BigDecimal amount, String currency) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record PassengerData(String ticketNumber, Amount passengerOriginalAmount, Amount passengerRefundAmount,
                         Amount passengerPenaltyAmount, int passengerNo) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Quote(String providerId, String actionType, String refundToken, Amount originalAmount,
                 Amount moneyBackAmount, Amount cancellationPenalty, List<PassengerData> passengerOriginalData,
                 String expiresAt) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record QuoteResponse(Quote quote) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Result(String status, Amount amountProcessed, Amount cancellationPenalty) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RefundResponse(Result result) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Error(String errorMessage, String errorCode) {}

    @Override
    public boolean refunds(String supplierName) {
        return supplierName != null && PROVIDERS.containsKey(supplierName);
    }

    @Override
    public QuoteAnswer quote(SupplierAccount account, RefundBooking booking, List<Integer> passengerNos,
                             String correlationId) {
        QuoteRequest request = new QuoteRequest(PROVIDERS.get(booking.book().supplierName()), recordLocator(booking),
                booking.money().supplierOrderId(), account.credential("PCC_NAME").orElse(null), booking.leadLastName(),
                passengerNos, passengerNos.stream().map(no -> new QuotePassenger(no, booking.ticketNumbers(no)))
                .toList());
        Quote quote;
        try {
            quote = jsonMapper.readValue(post(account, QUOTE_PATH, request, account.readTimeoutMs(), correlationId),
                    QuoteResponse.class).quote();
        } catch (RestClientResponseException e) {
            String message = error(e).map(CoreServiceRefundClient::message).orElse(null);
            return QuoteAnswer.failed(e.getStatusCode().value(), Objects.requireNonNullElse(message, NO_ANSWER));
        } catch (RestClientException | JacksonException | IllegalArgumentException e) {
            log.warn("[CoreServiceRefundClient][quote] booking={} {}", booking.bookingRef(), e.getMessage());
            return QuoteAnswer.failed(500, NO_ANSWER);
        }
        if (quote == null || quote.refundToken() == null || quote.moneyBackAmount() == null) {
            return QuoteAnswer.failed(500, "The supplier sent no refund quote.");
        }
        List<PassengerQuote> passengers = quote.passengerOriginalData() == null ? List.of()
                : quote.passengerOriginalData().stream().filter(Objects::nonNull).map(p -> new PassengerQuote(
                        p.passengerNo(), p.ticketNumber(), amount(p.passengerOriginalAmount()),
                        amount(p.passengerRefundAmount()), amount(p.passengerPenaltyAmount()))).toList();
        return new QuoteAnswer(quote.providerId(), quote.actionType(), quote.refundToken(),
                amount(quote.originalAmount()), amount(quote.moneyBackAmount()), amount(quote.cancellationPenalty()),
                passengers, quote.expiresAt(), null, 200);
    }

    @Override
    public SupplierAnswer refund(SupplierAccount account, RefundBooking booking, String refundToken,
                                 String correlationId) {
        if (account.credential("CORESERVICE_URL").isEmpty()) {
            return new SupplierAnswer.Refused(NdcAfterSalesClient.NOT_CONFIGURED);
        }
        RefundRequest request = new RefundRequest(recordLocator(booking), refundToken,
                booking.money().supplierOrderId(), account.credential("PCC_NAME").orElse(null),
                booking.leadLastName());
        Result result;
        try {
            result = jsonMapper.readValue(post(account, REFUND_PATH, request, ACTION_TIMEOUT_MS, correlationId),
                    RefundResponse.class).result();
        } catch (RestClientResponseException e) {
            // Its 5xx do not say whether the airline had already cancelled.
            return CallFailure.classify(e.getStatusCode().value(), false,
                    error(e).map(CoreServiceRefundClient::message).orElse(null), e);
        } catch (RestClientException e) {
            return CallFailure.classify(0, false, e.getMessage(), e);
        } catch (JacksonException | IllegalArgumentException e) {
            return new SupplierAnswer.Unknown("Unreadable refund answer");
        }
        String status = result == null ? null : result.status();
        if ("COMPLETED".equals(status)) {
            return new SupplierAnswer.Refunded(amount(result.amountProcessed()), amount(result.cancellationPenalty()),
                    result.amountProcessed() != null && result.cancellationPenalty() != null);
        }
        return "FAILED".equals(status) ? new SupplierAnswer.Refused(null)
                : new SupplierAnswer.Unknown("Supplier refund status: " + status);
    }

    private String post(SupplierAccount account, String path, Object request, int readTimeoutMs,
                        String correlationId) {
        String url = account.credential("CORESERVICE_URL").orElse("");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(account.connectTimeoutMs()));
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().requestFactory(factory).build().post()
                .uri(url.endsWith("/") ? url + path : url + "/" + path)
                .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                .header("X-API-KEY", account.credential("CORESERVICE_X_API_KEY").orElse(""))
                .header("Client-Id", "Core-Service")
                .header("X-Correlation-Id", correlationId == null ? "" : correlationId)
                .body(jsonMapper.writeValueAsString(request))
                .retrieve().body(String.class);
    }

    private Optional<Error> error(RestClientResponseException e) {
        try {
            return Optional.ofNullable(jsonMapper.readValue(e.getResponseBodyAsString(), Error.class));
        } catch (JacksonException unreadable) {
            return Optional.empty();
        }
    }

    private static String message(Error error) {
        if (error.errorMessage() != null && !error.errorMessage().isBlank()) {
            return error.errorMessage();
        }
        return error.errorCode();
    }

    /** The supplier PNR, or the airline PNR when empty (low-cost carriers). */
    private static String recordLocator(RefundBooking booking) {
        String pnr = booking.supplierPnr();
        return pnr != null && !pnr.isBlank() ? pnr : booking.airlinePnr();
    }

    private static BigDecimal amount(Amount amount) {
        return amount == null || amount.amount() == null ? BigDecimal.ZERO : amount.amount();
    }
}

package com.odeysys.common.flight.service;

import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.flight.client.BookConnector;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

/**
 * Issues the tickets of book and pay, at once for the wallet or after the bank confirmed. The supplier credentials are
 * read when the call is made and never stored with the waiting payment.
 */
@Service
@RequiredArgsConstructor
public class NewBookingTicketing implements BankTicketing {

    public static final String FLOW = "BOOK";

    private final SupplierAccountRepository accounts;
    private final List<BookConnector> connectors;
    private final JsonMapper jsonMapper;

    /** @param call what the supplier is asked to book; holds the passengers' documents */
    public record Order(int agencyGroupId, int branchGroupId, int credentialId, HoldConnector.HoldCall call) {
    }

    /** The supplier account and its connector; empty when the agency cannot book with it (any more). */
    private record Route(SupplierAccount account, BookConnector connector) {
    }

    public boolean available(int agencyGroupId, int branchGroupId, int credentialId) {
        return route(agencyGroupId, branchGroupId, credentialId).isPresent();
    }

    public boolean supportsExtras(int agencyGroupId, int branchGroupId, int credentialId, SelectedExtras extras) {
        return route(agencyGroupId, branchGroupId, credentialId)
                .filter(route -> route.connector().supportsExtras(route.account(), extras)).isPresent();
    }

    public TicketOutcome issue(Order order) {
        return route(order.agencyGroupId(), order.branchGroupId(), order.credentialId())
                .map(route -> route.connector().book(route.account(), order.call()))
                .orElseGet(() -> TicketOutcome.failed("ERR", "The supplier account is no longer available"));
    }

    public String payload(Order order) {
        return jsonMapper.writeValueAsString(order);
    }

    @Override
    public String flow() {
        return FLOW;
    }

    @Override
    public TicketOutcome issue(PendingBankPayment pending) {
        return issue(jsonMapper.readValue(pending.payload(), Order.class));
    }

    private Optional<Route> route(int agencyGroupId, int branchGroupId, int credentialId) {
        return accounts.findSearchAccounts(agencyGroupId, branchGroupId).stream()
                .filter(account -> account.credentialId() == credentialId).findFirst()
                .flatMap(account -> connectors.stream().filter(c -> c.supports(account)).findFirst()
                        .map(connector -> new Route(account, connector)));
    }
}

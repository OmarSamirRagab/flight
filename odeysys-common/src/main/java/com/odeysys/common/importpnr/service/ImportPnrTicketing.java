package com.odeysys.common.importpnr.service;

import com.odeysys.common.bookingpayment.client.BankTicketing;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.connector.ImportPnrConnector.TicketOrder;
import com.odeysys.common.connector.SupplierConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

/**
 * Tickets an imported PNR, at once for the wallet or after the bank confirmed. The supplier credentials are read when
 * the call is made and never stored with the waiting payment.
 */
@Service
@RequiredArgsConstructor
public class ImportPnrTicketing implements BankTicketing {

    public static final String FLOW = "IMPORT_PNR";

    private final SupplierAccountRepository accounts;
    private final List<ImportPnrConnector> connectors;
    private final JsonMapper jsonMapper;

    public record Order(int agencyGroupId, int branchGroupId, int credentialId, TicketOrder order) {
    }

    private record Route(SupplierAccount account, ImportPnrConnector connector) {
    }

    public boolean available(int agencyGroupId, int branchGroupId, int credentialId) {
        return route(agencyGroupId, branchGroupId, credentialId).isPresent();
    }

    public TicketOutcome issue(Order order) {
        return route(order.agencyGroupId(), order.branchGroupId(), order.credentialId())
                .map(route -> route.connector().issue(route.account(), order.order()))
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
                .flatMap(account -> SupplierConnector.find(connectors, account.supplierName())
                        .map(connector -> new Route(account, connector)));
    }
}

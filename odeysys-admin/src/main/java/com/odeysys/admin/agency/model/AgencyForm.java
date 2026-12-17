package com.odeysys.admin.agency.model;

import com.odeysys.admin.agency.dto.AgencyFinance.TargetDate;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRequest.BankAccount;

import java.time.LocalDate;
import java.util.List;

/** A checked {@link AgencyRequest} with its lists as they are stored. The first contact is the owner. */
public record AgencyForm(AgencyRequest request, List<Contact> contacts, List<BankAccount> bankAccounts,
                         List<TargetDate> targets, List<PaymentOption> paymentOptions, List<Integer> productIds,
                         List<SupplierLink> suppliers, List<Pcc> pccs, List<Integer> blueScreenCredentialIds,
                         List<Integer> reissueCredentialIds) {

    public record Contact(String name, String email, String phone) {
    }

    /** {@code usage}: 1 booking, 2 top-up, 3 both. {@code surcharge}: bank charge, null to inherit it. */
    public record PaymentOption(int id, int usage, Double surcharge) {
    }

    public record SupplierLink(int supplierId, Integer credentialId, String description) {
    }

    /** {@code codeType}: 0 search, 1 ticketing. */
    public record Pcc(int supplierId, int credentialId, int codeType, String managerName, String description) {
    }

    /** {@code type}: 0 contract, 1 logo. */
    public record StoredFile(int type, String path, LocalDate start, LocalDate end) {
    }

    public Contact owner() {
        return contacts.getFirst();
    }
}

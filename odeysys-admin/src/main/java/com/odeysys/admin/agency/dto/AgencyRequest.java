package com.odeysys.admin.agency.dto;

import com.odeysys.admin.agency.dto.AgencyDetails.CredentialId;
import com.odeysys.admin.agency.dto.AgencyFinance.Surcharge;
import com.odeysys.admin.agency.dto.AgencyFinance.TargetDate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The agency form. Phone numbers look like {@code +20-1001234567}.
 *
 * @param approvalStatus 0 pending, 1 approved, 2 rejected; a new agency is always pending
 */
public record AgencyRequest(int branchId, String name, int countryId, int cityId, int stateId, Boolean iata,
                            String iataNumber, String postOffice, String companyUrl, String faxNumber,
                            String phoneNumber, String address1, String address2, Owner agencyOwner,
                            List<Document> documents, Logo logo, List<TravelContact> travelContacts,
                            List<BankAccount> bankAccounts, Payment paymentSetting,
                            List<Supplier> productAccessDetails, List<CredentialId> blueScreenCredentials,
                            List<CredentialId> reissueCredentials, List<Integer> productIds, boolean importPNROption,
                            boolean transferPnrOption, boolean autoReissueEnabled, boolean searchResultLimitIsEnabled,
                            boolean nativeCommandEnabled, boolean refundAllowed, Integer approvalStatus,
                            Integer agencyLegalType, String remarks) {

    public record Owner(String contactPerson, String email, String phoneNumber) {
    }

    public record TravelContact(String name, String email, String phoneNumber) {
    }

    /** {@code docId}: the uuid of an upload, or the path of a document the agency already has. */
    public record Document(String docId, LocalDate startDate, LocalDate endDate) {
    }

    /** {@code logoId}: as {@code docId}. */
    public record Logo(String logoId) {
    }

    public record BankAccount(String accountNumber, Integer accountType, String bankName) {
    }

    /** Without both the booking and the top-up list, {@code paymentOptionIds} can be used for either. */
    public record Payment(Integer invoiceGeneration, BigDecimal creditLimit, BigDecimal topUpLimit,
                          List<TargetDate> targetDates, Integer creditTerm, BigDecimal reachingPercentage,
                          Integer warningPrompt, Integer outstandingThreshold, boolean creditAgency,
                          List<Integer> paymentOptionIds, List<Integer> bookingPaymentOptionIds,
                          List<Integer> topUpPaymentOptionIds, List<Surcharge> paymentOptionSurcharges) {
    }

    public record Supplier(Integer supplierId, Integer credentialId, String description, Pccs airlineSupplierCredential) {
    }

    /** The accounts of a GDS supplier; empty for other suppliers. */
    public record Pccs(List<Integer> credentialIds, String managerName, String description) {
    }
}

package com.odeysys.admin.agency.dto;

import com.odeysys.admin.agency.dto.AgencyFinance.PaymentSetting;

import java.util.List;

/**
 * Everything the agency form shows, of an agency or of a registration request (then most of it is empty).
 *
 * @param registrationRequestStatus of a registration request; null for an agency
 * @param suppliers                 the flight suppliers of the branch; those of the agency are checked
 */
public record AgencyDetails(String name, String code, Integer branchId, String branchName, String branchCode,
                            Integer countryId, String countryName, Integer cityId, String cityName, Integer stateId,
                            String stateName, boolean iata, String iataNumber, String postOffice, String companyUrl,
                            String faxNumber, String phoneNumber, String address1, String address2, Owner agencyOwner,
                            boolean searchResultLimitIsEnabled, boolean nativeCommandEnabled, boolean autoReissueEnabled,
                            List<CredentialId> reissueCredentials, List<Document> documents, Logo logo,
                            List<TravelContact> travelContacts, List<BankAccount> bankAccounts,
                            PaymentSetting paymentSetting, List<Integer> productIds, List<AgencySupplier> suppliers,
                            Boolean importPNROption, Boolean transferPnrOption, Integer status, Integer approvalStatus,
                            Integer agencyLegalType, String remarks, Integer registrationRequestStatus,
                            String agencyCategory, boolean refundAllowed, List<CredentialId> blueScreenCredentials) {

    public record Owner(String contactPerson, String email, String phoneNumber) {
    }

    public record TravelContact(String name, String email, String phoneNumber) {
    }

    /** Dates look like {@code 2026-01-31 00:00:00.0}, or are empty. */
    public record Document(String path, String startDate, String endDate) {
    }

    public record Logo(String path) {
    }

    public record BankAccount(String accountNumber, int accountType, String bankName) {
    }

    public record CredentialId(Integer credentialId) {
    }
}

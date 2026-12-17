package com.odeysys.admin.agency.dto;

import java.util.List;

/**
 * A flight supplier of the branch, as offered to its agency.
 *
 * @param supplierType      GDS (accounts are PCCs) or OTHER (one account)
 * @param credentialIds     the accounts the agency uses; null when asked for the branch alone
 * @param availableInBranch always false, as in legacy
 * @param checked           whether the agency uses the supplier, or is offered it when it is new
 */
public record AgencySupplier(Integer supplierId, String supplierName, String supplierType, String description,
                             Integer supplierStatus, List<Integer> credentialIds, List<Credential> credentialList,
                             boolean availableInBranch, boolean checked) {

    /** {@code credentialType}: S search or T ticketing; null for suppliers of type OTHER. */
    public record Credential(Integer credentialId, String credentialName, Integer credentialStatus,
                             String credentialType, String managerName, String description, boolean availableInBranch,
                             boolean autoReissueAllowed) {
    }
}

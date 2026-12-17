package com.odeysys.admin.topup.dto;

import java.math.BigDecimal;

/**
 * A top-up of the list (legacy {@code SearchTopUpRes}).
 *
 * @param bankRefNo reference of the top-up, not of the bank (legacy name)
 * @param createdBy user id
 */
public record TopUpRow(String customerName, String createdByAgencyStaff, String paymentMode, String paymentType,
                       String remarks, String approvalRemarks, String approvedRejectedBy, String receiptNo,
                       String bankRefNo, String docPath, BigDecimal amount, Integer status, String createdDate,
                       String createdBy, String organizationCode, String approvedRejectedDate) {
}

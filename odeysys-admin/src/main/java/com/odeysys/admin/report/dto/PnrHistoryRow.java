package com.odeysys.admin.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * One imported PNR (legacy {@code PnrImportHistoryDTO}).
 *
 * @param agentName  the agent's first name, as legacy's view
 * @param importDate as legacy {@code Timestamp.toString()} ("2026-12-01 10:22:33.0")
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"branchName", "agencyCode", "agencyName", "agentName", "spPnr", "supplierName", "importDate", "pccId",
        "officeId"})
public record PnrHistoryRow(String branchName, String agencyCode, String agencyName, String agentName, String spPnr,
                            String supplierName, String importDate, Integer pccId, String officeId) {
}

package com.odeysys.portal.report.model;

import com.odeysys.portal.report.dto.TotalDueRow;

import java.sql.Timestamp;

/** Total due report row with the unrounded amount the spreadsheet shows. */
public record TotalDueData(TotalDueRow row, Timestamp invoiceTime, double amount) {
}

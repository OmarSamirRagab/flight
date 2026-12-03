package com.odeysys.portal.report.model;

import com.odeysys.portal.report.dto.StatementRow;

import java.sql.Timestamp;

/** Statement report row with its raw columns. */
public record StatementData(StatementRow row, Timestamp issued, String orgId, double amount, int type) {
}

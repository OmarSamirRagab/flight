package com.odeysys.portal.report.model;

import com.odeysys.portal.report.dto.SalesReportRow;

import java.sql.Timestamp;

/** Sales report row with the unrounded amounts the spreadsheet shows. */
public record SalesData(SalesReportRow row, Timestamp paymentTime, String currency, double payable, double markup,
                        double sales) {
}

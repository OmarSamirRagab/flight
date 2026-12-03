package com.odeysys.portal.report.dto;

/** Date validation of the report requests ({@code yyyy-MM-dd}); not part of the API. */
final class ReportDates {

    static final String DATE = "^\\d{4}-\\d{2}-\\d{2}$";
    static final String BAD_DATE = "Invalid date format. Expected yyyy-MM-dd.";

    private ReportDates() {
    }
}

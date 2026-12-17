package com.odeysys.admin.report.service;

import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/** The days of the reports that take yyyy-MM-dd or dd-MM-yyyy and at most 60 days (legacy {@code CommonDateUtil}). */
final class ReportDays {

    static final String RANGE_TOO_LONG = "Date range should be less than 60 days";
    private static final DateTimeFormatter DAY_FIRST = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private ReportDays() {
    }

    /** yyyy-MM-dd or dd-MM-yyyy; anything else is 400 (legacy 500). */
    static LocalDate parse(String value) {
        if (value == null) {
            throw new BadRequestException("Date cannot be null");
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(value, DAY_FIRST);
            } catch (DateTimeParseException again) {
                throw new BadRequestException("Invalid date format: " + value);
            }
        }
    }

    /** 60 days at most between the two, as legacy (409); an end before the start finds nothing. */
    static void checkRange(LocalDate start, LocalDate end) {
        if (ChronoUnit.DAYS.between(start, end) > 60) {
            throw new ConflictException(RANGE_TOO_LONG);
        }
    }
}

package com.odeysys.common.bookingdetails.service;

import com.odeysys.common.bookingdetails.model.RefundAction;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;

/** Legacy {@code PaymentHelper.generateRandomOrderId}: prefix, kind, yyMMdd and 6 random letters or digits. */
@Component
public class RefundIds {

    private static final String ALPHANUMERIC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyMMdd");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String prefix;

    public RefundIds(@Value("${odeysys.portal.booking-ref-prefix:}") String prefix) {
        this.prefix = prefix;
    }

    public String request(RefundAction action) {
        return next(action.idSuffix());
    }

    public String refund() {
        return next(RefundAction.REFUND.idSuffix());
    }

    public String creditNote() {
        return next("-CRDN");
    }

    private String next(String kind) {
        return prefix + kind + DATE.format(LocalDate.now()) + RANDOM.ints(6, 0, ALPHANUMERIC.length())
                .mapToObj(i -> String.valueOf(ALPHANUMERIC.charAt(i))).collect(Collectors.joining());
    }
}

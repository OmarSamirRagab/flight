package com.odeysys.common.otp.service;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.Phonenumber;
import com.google.i18n.phonenumbers.PhoneNumberUtil;

import java.util.regex.Pattern;

/** Phone/email validation and masking, identical to legacy {@code PhoneNumberValidator} and {@code InputValidation}. */
public final class ContactFormats {

    private static final PhoneNumberUtil PHONE_UTIL = PhoneNumberUtil.getInstance();
    private static final Pattern EMAIL = Pattern.compile(
            "^[_A-Za-z0-9-\\+]+(\\.[_A-Za-z0-9-]+)*@[A-Za-z0-9-]+(\\.[A-Za-z0-9]+)*(\\.[A-Za-z]{2,})$");

    private ContactFormats() {
    }

    /** True for a mobile (or fixed-line-or-mobile) number written with its country code, e.g. {@code +971-501234567}. */
    public static boolean isValidMobileNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            Phonenumber.PhoneNumber number = PHONE_UTIL.parse(raw, null);
            if (!PHONE_UTIL.isValidNumber(number)) {
                return false;
            }
            PhoneNumberUtil.PhoneNumberType type = PHONE_UTIL.getNumberType(number);
            return type == PhoneNumberUtil.PhoneNumberType.MOBILE
                    || type == PhoneNumberUtil.PhoneNumberType.FIXED_LINE_OR_MOBILE;
        } catch (NumberParseException e) {
            return false;
        }
    }

    public static boolean isValidEmail(String email) {
        return email != null && EMAIL.matcher(email).matches();
    }

    /** {@code +971-501234567} -> {@code (+971)XXXXXX567}. */
    public static String maskPhoneNumber(String phoneNumber) {
        if (phoneNumber == null || phoneNumber.length() < 3) {
            return phoneNumber;
        }
        String phoneCode = "";
        String number = phoneNumber;
        String[] parts = phoneNumber.split("-");
        if (parts.length > 1) {
            phoneCode = "(" + parts[0] + ")";
            number = parts[1];
        }
        // Legacy throws on a 1-2 digit local part after the code; keep it as is instead.
        if (number.length() < 3) {
            return phoneCode + number;
        }
        String lastThree = number.substring(number.length() - 3);
        return phoneCode + number.substring(0, number.length() - 3).replaceAll("\\d", "X") + lastThree;
    }

    /** {@code john.doe@x.com} -> {@code joXXXXXe@x.com}. */
    public static String maskEmail(String email) {
        if (email == null || email.isEmpty()) {
            return email;
        }
        int at = email.indexOf('@');
        if (at == -1) {
            return email;
        }
        String local = email.substring(0, at);
        String domain = email.substring(at);
        int len = local.length();
        if (len <= 3) {
            return "X".repeat(len) + domain;
        }
        if (len == 4) {
            return local.charAt(0) + "XXX" + domain;
        }
        return local.substring(0, 2) + "X".repeat(Math.max(3, len - 3)) + local.substring(len - 1) + domain;
    }
}

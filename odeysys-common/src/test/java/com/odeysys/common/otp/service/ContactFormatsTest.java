package com.odeysys.common.otp.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Expected values follow the legacy InputValidation / PhoneNumberValidator behaviour. */
class ContactFormatsTest {

    @Test
    void masksPhoneKeepingCodeAndLastThreeDigits() {
        assertThat(ContactFormats.maskPhoneNumber("+971-501234567")).isEqualTo("(+971)XXXXXX567");
        assertThat(ContactFormats.maskPhoneNumber("501234567")).isEqualTo("XXXXXX567");
        assertThat(ContactFormats.maskPhoneNumber("12")).isEqualTo("12");
    }

    @Test
    void masksEmailLikeLegacy() {
        assertThat(ContactFormats.maskEmail("abc@x.com")).isEqualTo("XXX@x.com");
        assertThat(ContactFormats.maskEmail("abcd@x.com")).isEqualTo("aXXX@x.com");
        assertThat(ContactFormats.maskEmail("john.doe@x.com")).isEqualTo("joXXXXXe@x.com");
        assertThat(ContactFormats.maskEmail("no-at-sign")).isEqualTo("no-at-sign");
    }

    @Test
    void validatesMobileNumbersWithCountryCode() {
        assertThat(ContactFormats.isValidMobileNumber("+971-501234567")).isTrue();
        assertThat(ContactFormats.isValidMobileNumber("+20-1012345678")).isTrue();
        assertThat(ContactFormats.isValidMobileNumber("501234567")).isFalse();
        assertThat(ContactFormats.isValidMobileNumber(null)).isFalse();
    }

    @Test
    void validatesEmail() {
        assertThat(ContactFormats.isValidEmail("a.b@c.com")).isTrue();
        assertThat(ContactFormats.isValidEmail("a@b")).isFalse();
    }
}

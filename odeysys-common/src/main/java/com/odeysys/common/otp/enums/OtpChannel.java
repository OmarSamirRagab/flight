package com.odeysys.common.otp.enums;

import java.util.Arrays;
import java.util.Optional;

/** OTP delivery channels; codes are {@code MESSAGING_SERVICE_CHANNELS.Id} values (legacy {@code OTPChannels}). */
public enum OtpChannel {

    WHATSAPP(1),
    TwoFactorAuthentication(2),
    EMAIL(3),
    SMS(4);

    private final int code;

    OtpChannel(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public boolean isPhone() {
        return this == SMS || this == WHATSAPP;
    }

    public static Optional<OtpChannel> fromCode(Integer code) {
        return code == null ? Optional.empty()
                : Arrays.stream(values()).filter(c -> c.code == code).findFirst();
    }
}

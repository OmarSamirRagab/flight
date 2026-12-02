package com.odeysys.common.flight.supplier;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CredentialCipherTest {

    // Test-only key and IV, not a real one.
    private static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef".getBytes());
    private static final String IV = "fedcba9876543210";

    @Test
    void decryptsWhatLegacyAesUtilEncrypted() {
        CredentialCipher cipher = new CredentialCipher(KEY, IV);
        String encrypted = cipher.encrypt("https://ndc.example");
        assertThat(encrypted).isNotEqualTo("https://ndc.example");
        assertThat(cipher.decrypt(encrypted)).isEqualTo("https://ndc.example");
    }

    @Test
    void unreadableValueFailsWithoutEchoingIt() {
        CredentialCipher cipher = new CredentialCipher(KEY, IV);
        assertThatThrownBy(() -> cipher.decrypt("not-base64-secret"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("not-base64-secret");
    }

    @Test
    void missingKeyIsReported() {
        CredentialCipher cipher = new CredentialCipher("", "");
        assertThat(cipher.isConfigured()).isFalse();
        assertThatThrownBy(() -> cipher.decrypt("x")).hasMessageContaining("not configured");
    }
}

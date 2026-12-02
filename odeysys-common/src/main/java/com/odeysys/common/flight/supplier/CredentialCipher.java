package com.odeysys.common.flight.supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;

/**
 * Decrypts supplier credential values ({@code TT_TS_SUPPLIER_CREDENTIAL_VALUES.VALUE}) the way legacy
 * {@code AESEncryptionUtil} encrypted them: AES/CBC/PKCS5Padding, Base64 key, UTF-8 IV of 16 characters. The key and
 * IV are the legacy {@code encode.key} / {@code encode.vector} values, given as environment variables only.
 */
@Component
public class CredentialCipher {

    private final String key;
    private final String vector;

    public CredentialCipher(@Value("${odeysys.flight.credentials.key:}") String key,
                            @Value("${odeysys.flight.credentials.vector:}") String vector) {
        this.key = key;
        this.vector = vector;
    }

    public boolean isConfigured() {
        return !key.isBlank() && !vector.isBlank();
    }

    /** @throws IllegalStateException when the key is missing or the value cannot be decrypted (message has no value) */
    public String decrypt(String encrypted) {
        if (!isConfigured()) {
            throw new IllegalStateException("Supplier credential key is not configured");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(key), "AES"),
                    new IvParameterSpec(vector.getBytes(StandardCharsets.UTF_8)));
            return new String(cipher.doFinal(Base64.getDecoder().decode(encrypted.trim())), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Supplier credential value could not be decrypted", e);
        }
    }

    /** For tests and tools: the inverse of {@link #decrypt}. */
    public String encrypt(String plain) {
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(key), "AES"),
                    new IvParameterSpec(vector.getBytes(StandardCharsets.UTF_8)));
            return Base64.getEncoder().encodeToString(cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Supplier credential value could not be encrypted", e);
        }
    }
}

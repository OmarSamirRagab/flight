package com.odeysys.common.security.password;

import com.odeysys.common.settings.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Password rules, port of legacy {@code PasswordValidator.validatePasswordWithVariableLength}: same order of checks
 * and same messages (the frontend shows them). Lengths come from {@code TT_TS_SETTINGS} {@code MIN_LENGTH} /
 * {@code MAX_LENGTH}.
 */
@Component
@RequiredArgsConstructor
public class PasswordPolicy {

    public static final String MIN_LENGTH = "MIN_LENGTH";
    public static final String MAX_LENGTH = "MAX_LENGTH";
    public static final String SAME_AS_OLD = "Old password and new password should not be same";
    public static final String NOT_SAME_AS_CONFIRMATION = "New password does not match confirmation password.";

    private static final Pattern LOWER = Pattern.compile("[a-z]");
    private static final Pattern UPPER = Pattern.compile("[A-Z]");
    private static final Pattern SPECIAL = Pattern.compile("[!@#_$%^&>*()]");
    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern SPACE = Pattern.compile("\\s");

    private final SystemSettingService settings;
    private final PasswordEncoder passwordEncoder;

    public record Lengths(int minLength, int maxLength) {
    }

    public Lengths lengths() {
        return new Lengths(settings.getRequiredInt(MIN_LENGTH), settings.getRequiredInt(MAX_LENGTH));
    }

    /**
     * @param newPassword  the requested password
     * @param currentHash  the user's current BCrypt hash (the new password must differ from it); may be null
     * @return the first rule broken, or empty when the password is acceptable
     */
    public Optional<String> check(String newPassword, String currentHash) {
        return check(newPassword, newPassword, currentHash);
    }

    /**
     * Same rules with the legacy confirmation check (second, after the length), for the forms that send a
     * confirmation (admin change and reset password).
     *
     * @param confirmation the repeated password; must equal {@code newPassword}
     */
    public Optional<String> check(String newPassword, String confirmation, String currentHash) {
        Lengths lengths = lengths();
        if (newPassword == null || newPassword.length() < lengths.minLength() || newPassword.length() > lengths.maxLength()) {
            return Optional.of(String.format("Password length must be between %d and %d",
                    lengths.minLength(), lengths.maxLength()));
        }
        if (!newPassword.equals(confirmation)) {
            return Optional.of(NOT_SAME_AS_CONFIRMATION);
        }
        if (currentHash != null && (newPassword.equals(currentHash) || matches(newPassword, currentHash))) {
            return Optional.of(SAME_AS_OLD);
        }
        Pattern full = Pattern.compile("^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[!@#$%^&*()_])[A-Za-z\\d!@#$%^&*()_]{"
                + lengths.minLength() + "," + lengths.maxLength() + "}$");
        if (full.matcher(newPassword).matches()) {
            return Optional.empty();
        }
        if (!LOWER.matcher(newPassword).find()) {
            return Optional.of("Password must contain at least one lowercase letter");
        }
        if (!UPPER.matcher(newPassword).find()) {
            return Optional.of("Password must contain at least one uppercase letter");
        }
        if (!SPECIAL.matcher(newPassword).find()) {
            return Optional.of("Password must contain at least one special character");
        }
        if (!DIGIT.matcher(newPassword).find()) {
            return Optional.of("Password must contain at least one number");
        }
        if (SPACE.matcher(newPassword).find()) {
            return Optional.of("Password cannot contain space character");
        }
        return Optional.of("Password should be combination of english letters, one number and one special character.");
    }

    private boolean matches(String raw, String hash) {
        try {
            return passwordEncoder.matches(raw, hash.trim());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

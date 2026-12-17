package com.odeysys.common.security.password;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** First password of a user created by somebody else; it is e-mailed to them. */
public final class PasswordGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final String LOWER = "abcdefghijkmnpqrstuvwxyz";
    private static final String DIGITS = "23456789";
    private static final String SPECIAL = "!@#$%^&*";

    private PasswordGenerator() {
    }

    /** 8-10 characters with at least one capital, two digits and one special character (legacy rule: 6-10). */
    public static String generate() {
        int length = 8 + RANDOM.nextInt(3);
        List<Character> chars = new ArrayList<>();
        chars.add(pick(UPPER));
        chars.add(pick(DIGITS));
        chars.add(pick(DIGITS));
        chars.add(pick(SPECIAL));
        while (chars.size() < length) {
            chars.add(pick(UPPER + LOWER + DIGITS));
        }
        Collections.shuffle(chars, RANDOM);
        StringBuilder password = new StringBuilder();
        chars.forEach(password::append);
        return password.toString();
    }

    private static char pick(String characters) {
        return characters.charAt(RANDOM.nextInt(characters.length()));
    }
}

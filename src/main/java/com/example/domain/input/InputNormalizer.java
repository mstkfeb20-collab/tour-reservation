package com.example.domain.input;

import java.util.Optional;

/** Common normalizers for screen text and numeric input. Password input must not use these methods. */
public final class InputNormalizer {

    private InputNormalizer() {
    }

    public static Optional<String> strippedText(String input) {
        if (!TextInput.isValid(input)) {
            return Optional.empty();
        }
        return Optional.of(input.strip());
    }

    public static String wideDigits(String input) {
        if (input == null) {
            return null;
        }
        StringBuilder normalized = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            normalized.append(c >= '０' && c <= '９' ? (char) (c - '０' + '0') : c);
        }
        return normalized.toString();
    }
}

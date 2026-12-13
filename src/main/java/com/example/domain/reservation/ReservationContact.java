package com.example.domain.reservation;

import com.example.domain.input.HyphenatedDigits;
import com.example.domain.input.InputNormalizer;
import com.example.domain.member.EmailAddress;
import java.util.Optional;

/** SC-07の代表者連絡先を正規化した値。 */
public record ReservationContact(String phone, String email) {

    public static Optional<ReservationContact> parse(String phone, String email) {
        Optional<String> normalizedPhone = InputNormalizer.strippedText(phone)
            .flatMap(HyphenatedDigits::normalize)
            .filter(value -> value.length() >= 10 && value.length() <= 11);
        Optional<String> normalizedEmail = InputNormalizer.strippedText(email)
            .filter(ReservationContact::hasEmailFormat)
            .filter(value -> value.codePointCount(0, value.length()) <= 254)
            .map(value -> EmailAddress.normalize(value).value());
        if (normalizedPhone.isEmpty() || normalizedEmail.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ReservationContact(normalizedPhone.get(), normalizedEmail.get()));
    }

    private static boolean hasEmailFormat(String value) {
        int at = value.indexOf('@');
        if (at < 1 || at != value.lastIndexOf('@')) {
            return false;
        }
        for (int i = 0; i < at; i++) {
            char c = value.charAt(i);
            if (!isAsciiAlphanumeric(c) && "._%+-".indexOf(c) < 0) {
                return false;
            }
        }
        String[] labels = value.substring(at + 1).split("\\.", -1);
        if (labels.length < 2) {
            return false;
        }
        for (String label : labels) {
            if (label.isEmpty() || label.startsWith("-") || label.endsWith("-")) {
                return false;
            }
            for (int i = 0; i < label.length(); i++) {
                if (!isAsciiAlphanumeric(label.charAt(i)) && label.charAt(i) != '-') {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isAsciiAlphanumeric(char value) {
        return value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z'
            || value >= '0' && value <= '9';
    }
}

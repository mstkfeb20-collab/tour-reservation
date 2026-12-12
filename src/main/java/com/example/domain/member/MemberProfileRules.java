package com.example.domain.member;

import com.example.domain.code.Gender;
import com.example.domain.input.ErrorSummary;
import com.example.domain.input.ErrorSummary.FieldError;
import com.example.domain.input.HyphenatedDigits;
import com.example.domain.input.InputNormalizer;
import com.example.domain.message.MessageId;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 会員情報変更の会員項目の検査と正規化（S-21-003/D-02005・D-02006・D-03001）。 */
public final class MemberProfileRules {

    public static final String LAST_NAME = "lastName";
    public static final String FIRST_NAME = "firstName";
    public static final String LAST_NAME_KANA = "lastNameKana";
    public static final String FIRST_NAME_KANA = "firstNameKana";
    public static final String BIRTH_DATE = "birthDate";
    public static final String GENDER = "gender";
    public static final String POSTAL_CODE = "postalCode";
    public static final String ADDRESS = "address";
    public static final String PHONE = "phone";
    public static final String EMAIL = "email";
    public static final String CURRENT_PW_FIELD = "currentPassword";
    public static final String PW_FIELD = "password";
    public static final String PW_CONFIRM_FIELD = "passwordConfirm";

    private static final int NAME_MAX = 50;
    private static final int ADDRESS_MAX = 255;
    private static final int EMAIL_MAX = 254;
    private static final int POSTAL_DIGITS = 7;
    private static final int PHONE_MIN_DIGITS = 10;
    private static final int PHONE_MAX_DIGITS = 11;
    private static final String LOCAL_SYMBOLS = ".!#$%&'*+/=?^_`{|}~-";

    private MemberProfileRules() {
    }

    public record Result(NewMember member, ErrorSummary errors) {

        public boolean isValid() {
            return member != null;
        }
    }

    public static Result validate(MemberProfileInput in) {
        Result profile = validateProfile(in);
        List<FieldError> errors = new ArrayList<>(profile.errors().errors());
        boolean changesPassword = in.password() != null && !in.password().isEmpty();
        if (changesPassword) {
            if (!com.example.domain.auth.NewPassword.isAcceptable(in.password())) {
                errors.add(error(PW_FIELD));
            }
            if (in.passwordConfirm() == null || !in.password().equals(in.passwordConfirm())) {
                errors.add(error(PW_CONFIRM_FIELD));
            }
            if (in.currentPassword() == null || in.currentPassword().isEmpty()) {
                errors.add(error(CURRENT_PW_FIELD));
            }
        } else if (in.passwordConfirm() != null && !in.passwordConfirm().isEmpty()) {
            errors.add(error(PW_CONFIRM_FIELD));
        }
        if (!errors.isEmpty()) {
            return new Result(null, new ErrorSummary(errors));
        }
        return profile;
    }

    public static Result validateProfile(MemberProfileInput in) {
        List<FieldError> errors = new ArrayList<>();
        String lastName = text(in.lastName(), LAST_NAME, NAME_MAX, errors);
        String firstName = text(in.firstName(), FIRST_NAME, NAME_MAX, errors);
        String lastNameKana = text(in.lastNameKana(), LAST_NAME_KANA, NAME_MAX, errors);
        String firstNameKana = text(in.firstNameKana(), FIRST_NAME_KANA, NAME_MAX, errors);
        LocalDate birthDate = birthDate(in.birthDate(), errors);
        Gender gender = gender(in.gender(), errors);
        String postalCode = digits(in.postalCode(), POSTAL_CODE, POSTAL_DIGITS, POSTAL_DIGITS, errors);
        String address = text(in.address(), ADDRESS, ADDRESS_MAX, errors);
        String phone = digits(in.phone(), PHONE, PHONE_MIN_DIGITS, PHONE_MAX_DIGITS, errors);
        String email = email(in.email(), errors);

        if (!errors.isEmpty()) {
            return new Result(null, new ErrorSummary(errors));
        }
        return new Result(new NewMember(lastName, firstName, lastNameKana, firstNameKana, birthDate, gender,
            postalCode, address, phone, email), ErrorSummary.none());
    }

    public static ErrorSummary fieldError(String field) {
        return new ErrorSummary(List.of(error(field)));
    }

    private static FieldError error(String field) {
        return new FieldError(field, MessageId.E_00001);
    }

    private static Optional<String> stripped(String value) {
        Optional<String> normalized = InputNormalizer.strippedText(value);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        String s = normalized.get();
        return s.isEmpty() ? Optional.empty() : Optional.of(s);
    }

    private static String text(String value, String field, int max, List<FieldError> errors) {
        Optional<String> s = stripped(value).filter(v -> v.codePointCount(0, v.length()) <= max);
        if (s.isEmpty()) {
            errors.add(error(field));
            return null;
        }
        return s.get();
    }

    private static String digits(String value, String field, int min, int max, List<FieldError> errors) {
        Optional<String> normalized = InputNormalizer.strippedText(value)
            .flatMap(HyphenatedDigits::normalize)
            .filter(d -> d.length() >= min && d.length() <= max);
        if (normalized.isEmpty()) {
            errors.add(error(field));
            return null;
        }
        return normalized.get();
    }

    private static String email(String value, List<FieldError> errors) {
        Optional<String> s = stripped(value)
            .filter(v -> v.length() <= EMAIL_MAX && hasEmailFormat(v));
        if (s.isEmpty()) {
            errors.add(error(EMAIL));
            return null;
        }
        return EmailAddress.normalize(s.get()).value();
    }

    private static LocalDate birthDate(String value, List<FieldError> errors) {
        try {
            return LocalDate.parse(stripped(value).orElse(""));
        } catch (DateTimeParseException e) {
            errors.add(error(BIRTH_DATE));
            return null;
        }
    }

    private static Gender gender(String value, List<FieldError> errors) {
        for (Gender g : Gender.values()) {
            if (g.name().equals(value)) {
                return g;
            }
        }
        errors.add(error(GENDER));
        return null;
    }

    private static boolean hasEmailFormat(String value) {
        int at = value.indexOf('@');
        if (at < 1 || at != value.lastIndexOf('@')) {
            return false;
        }
        for (int i = 0; i < at; i++) {
            char c = value.charAt(i);
            if (!isAsciiAlnum(c) && LOCAL_SYMBOLS.indexOf(c) < 0) {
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
                char c = label.charAt(i);
                if (!isAsciiAlnum(c) && c != '-') {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isAsciiAlnum(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }
}

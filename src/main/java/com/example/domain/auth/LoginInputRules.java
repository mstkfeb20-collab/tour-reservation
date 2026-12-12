package com.example.domain.auth;

import com.example.domain.input.ErrorSummary;
import com.example.domain.input.ErrorSummary.FieldError;
import com.example.domain.input.InputNormalizer;
import com.example.domain.message.MessageId;
import java.util.ArrayList;
import java.util.List;

/** ログイン画面の必須・メール形式の検査。パスワードの規則は照合時に適用する。 */
public final class LoginInputRules {

    private static final String EMAIL = "email";
    private static final String PW_FIELD = "password";
    private static final String LOCAL_SYMBOLS = ".!#$%&'*+/=?^_`{|}~-";

    private LoginInputRules() {
    }

    public static ErrorSummary validate(String email, String password) {
        List<FieldError> errors = new ArrayList<>();
        if (!validEmail(email)) {
            errors.add(error(EMAIL));
        }
        if (password == null || password.isEmpty()) {
            errors.add(error(PW_FIELD));
        }
        return new ErrorSummary(errors);
    }

    private static boolean validEmail(String input) {
        if (input == null) {
            return false;
        }
        String value = InputNormalizer.strippedText(input).orElse("");
        if (value.isEmpty() || value.length() > 254) {
            return false;
        }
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

    private static FieldError error(String field) {
        return new FieldError(field, MessageId.E_00001);
    }
}

package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.auth.LoginInputRules;
import com.example.domain.input.ErrorSummary;
import com.example.domain.message.MessageId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("ログイン入力の検査")
class LoginInputRulesTest {

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15003/2")
    @DisplayName("空欄と形式不正のメールアドレスを入力エラーにする")
    void requiredAndInvalidEmail() {
        assertThat(LoginInputRules.validate("", "").errors())
            .containsExactly(new ErrorSummary.FieldError("email", MessageId.E_00001),
                new ErrorSummary.FieldError("password", MessageId.E_00001));
        assertThat(LoginInputRules.validate("invalid-address", "Passw0rd!").errors())
            .containsExactly(new ErrorSummary.FieldError("email", MessageId.E_00001));
        assertThat(LoginInputRules.validate("user@example.com", "").errors())
            .containsExactly(new ErrorSummary.FieldError("password", MessageId.E_00001));
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15003/2")
    @Tag("S-12-001/D-03012/1")
    @DisplayName("形式が正しいメールと空白を含むパスワードを入力エラーにしない")
    void acceptsEmailAndPassesPasswordForAuthentication() {
        assertThat(LoginInputRules.validate(" user+tag@EXAMPLE.com ", " Passw0rd! ").hasErrors()).isFalse();
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15003/2")
    @DisplayName("メールアドレスの形式と長さを確認する")
    void validatesEmailPartsAndLength() {
        for (String invalid : new String[] {
            "user@", "user@localhost", "user@@example.com", "user name@example.com", "user@-example.com",
            "user@example-.com", "user@exam_ple.com", "用件@example.com", "u".repeat(250) + "@example.com"
        }) {
            assertThat(LoginInputRules.validate(invalid, "Passw0rd!").hasErrors()).as(invalid).isTrue();
        }
        for (String valid : new String[] {
            "user@example.com", "user.name+tag@sub.example.com", ".user@example.com", "a..b@example.com"
        }) {
            assertThat(LoginInputRules.validate(valid, "Passw0rd!").hasErrors()).as(valid).isFalse();
        }
    }
}

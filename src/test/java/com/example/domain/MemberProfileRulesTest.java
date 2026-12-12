package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.member.MemberProfileInput;
import com.example.domain.member.MemberProfileRules;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-21003")
@DisplayName("会員情報変更の入力検査（SC-12）")
class MemberProfileRulesTest {

    private static MemberProfileInput valid() {
        return new MemberProfileInput("山田", "太郎", "ヤマダ", "タロウ", "1980-01-31", "MALE", "100-0001",
            "東京都千代田区千代田1-1", "03-1234-5678", "taro@example.com", "", "", "");
    }

    private static MemberProfileRules.Result validate(UnaryOperator<MemberProfileInput> change) {
        return MemberProfileRules.validate(change.apply(valid()));
    }

    private static MemberProfileInput with(MemberProfileInput in, String field, String value) {
        return switch (field) {
            case "lastName" -> new MemberProfileInput(value, in.firstName(), in.lastNameKana(), in.firstNameKana(),
                in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "firstName" -> new MemberProfileInput(in.lastName(), value, in.lastNameKana(), in.firstNameKana(),
                in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "lastNameKana" -> new MemberProfileInput(in.lastName(), in.firstName(), value, in.firstNameKana(),
                in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "firstNameKana" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(), value,
                in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "birthDate" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), value, in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "gender" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), in.birthDate(), value, in.postalCode(), in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "address" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), value, in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "postalCode" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), in.birthDate(), in.gender(), value, in.address(), in.phone(), in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "phone" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(), value, in.email(),
                in.currentPassword(), in.password(), in.passwordConfirm());
            case "email" -> new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(),
                in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), value,
                in.currentPassword(), in.password(), in.passwordConfirm());
            default -> throw new IllegalArgumentException(field);
        };
    }

    private static MemberProfileInput password(String raw, String confirm) {
        return password("Current123", raw, confirm);
    }

    private static MemberProfileInput password(String current, String raw, String confirm) {
        MemberProfileInput in = valid();
        return new MemberProfileInput(in.lastName(), in.firstName(), in.lastNameKana(), in.firstNameKana(),
            in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
            current, raw, confirm);
    }

    @Test
    @Tag("S-26-003/D-15001/4")
    @DisplayName("メールアドレスの前後空白を除きドメイン部だけを小文字にする")
    void normalizesEmail() {
        var result = validate(in -> with(in, "email", " Taro.Y@EXAMPLE.Com "));

        assertThat(result.isValid()).isTrue();
        assertThat(result.member().email()).isEqualTo("Taro.Y@example.com");
    }

    @Test
    @Tag("S-26-003/D-15001/5")
    @DisplayName("郵便番号・電話番号は全角数字と指定ハイフンを受け付けて正規化する")
    void normalizesPostalCodeAndPhone() {
        var result = validate(in -> with(with(in, "postalCode", "１００-０００１"), "phone", "０３－1234-5678"));

        assertThat(result.isValid()).isTrue();
        assertThat(result.member().postalCode()).isEqualTo("1000001");
        assertThat(result.member().phone()).isEqualTo("0312345678");
    }

    @Test
    @Tag("S-26-003/D-15001/5")
    @DisplayName("郵便番号・電話番号は数字と指定ハイフン以外を拒否する")
    void rejectsOtherPostalAndPhoneCharacters() {
        for (String value : new String[] {"100 0001", "100_0001", "100ー0001", "１００〜０００１", "03-1234-567a"}) {
            assertThat(validate(in -> with(in, "postalCode", value)).isValid()).as(value).isFalse();
            assertThat(validate(in -> with(in, "phone", value)).isValid()).as(value).isFalse();
        }
    }

    @Test
    @Tag("S-26-003/D-15001/1")
    @DisplayName("会員情報の必須項目と性別コードを検査する")
    void requiresEveryProfileFieldAndKnownGender() {
        for (String field : new String[] {"lastName", "firstName", "lastNameKana", "firstNameKana", "birthDate",
            "gender", "postalCode", "address", "phone", "email"}) {
            var result = validate(in -> with(in, field, ""));
            assertThat(result.isValid()).as(field).isFalse();
            assertThat(result.errors().errors()).extracting(error -> error.fieldName()).contains(field);
        }
        assertThat(validate(in -> with(in, "gender", "OTHER")).isValid()).isFalse();
        assertThat(validate(in -> with(in, "email", "not-an-email")).isValid()).isFalse();
        assertThat(validate(in -> with(in, "lastName", "山\u0000田")).isValid()).isFalse();
        assertThat(validate(in -> with(in, "address", "東京\n都")).isValid()).isFalse();
    }

    @Test
    @Tag("S-26-003/D-15001/6")
    @DisplayName("パスワード変更なしは現在値を要求せず、変更時は確認値を一致させる")
    void passwordIsOptionalAndConfirmationMustMatch() {
        assertThat(MemberProfileRules.validate(valid()).isValid()).isTrue();
        assertThat(MemberProfileRules.validate(password("Newpass123", "Newpass123")).isValid()).isTrue();
        assertThat(MemberProfileRules.validate(password("Newpass123", "Otherpass123")).isValid()).isFalse();
        assertThat(MemberProfileRules.validate(password("", "Newpass123", "Newpass123")).errors().errors())
            .extracting(error -> error.fieldName()).contains("currentPassword");
    }

    @Test
    @Tag("S-26-003/D-15001/7")
    @DisplayName("パスワードの空白・全角文字・印字可能ASCII以外を拒否する")
    void rejectsSpacesAndNonPrintableAsciiInNewPassword() {
        for (String value : new String[] {" Passw0rd1", "Passw0rd1 ", "Pass w0rd1", "　Passw0rd1",
            "Ｐassw0rd1", "Passw0rd１", "Passw0rd\u007f"}) {
            assertThat(MemberProfileRules.validate(password(value, value)).isValid()).as(value).isFalse();
        }
        assertThat(MemberProfileRules.validate(password("!a1~!a1~", "!a1~!a1~")).isValid()).isTrue();
    }

    @Test
    @Tag("S-26-003/D-15003/3")
    @DisplayName("氏名・住所は空白除去後に1文字から上限、メールは254文字まで受け付ける")
    void textLengthBoundaries() {
        for (String field : new String[] {"lastName", "firstName", "lastNameKana", "firstNameKana"}) {
            assertThat(validate(in -> with(in, field, "あ")).isValid()).as(field + " 1").isTrue();
            assertThat(validate(in -> with(in, field, " " + "あ".repeat(50) + "　")).isValid())
                .as(field + " 50").isTrue();
            assertThat(validate(in -> with(in, field, "あ".repeat(51))).isValid()).as(field + " 51").isFalse();
            assertThat(validate(in -> with(in, field, "　 ")).isValid()).as(field + " blank").isFalse();
        }
        assertThat(validate(in -> with(in, "address", "あ")).isValid()).isTrue();
        assertThat(validate(in -> with(in, "address", "あ".repeat(255))).isValid()).isTrue();
        assertThat(validate(in -> with(in, "address", "あ".repeat(256))).isValid()).isFalse();
        assertThat(validate(in -> with(in, "email", "u".repeat(242) + "@example.com")).isValid()).isTrue();
        assertThat(validate(in -> with(in, "email", "u".repeat(243) + "@example.com")).isValid()).isFalse();
    }

    @Test
    @Tag("S-26-003/D-15003/4")
    @DisplayName("郵便番号は正規化後7桁、電話番号は10〜11桁だけを受け付ける")
    void digitLengthBoundaries() {
        for (int length : new int[] {6, 7, 8}) {
            assertThat(validate(in -> with(in, "postalCode", "1".repeat(length))).isValid())
                .as("郵便番号 %s 桁", length).isEqualTo(length == 7);
        }
        for (int length : new int[] {9, 10, 11, 12}) {
            assertThat(validate(in -> with(in, "phone", "1".repeat(length))).isValid())
                .as("電話番号 %s 桁", length).isEqualTo(length == 10 || length == 11);
        }
    }

    @Test
    @Tag("S-26-003/D-15003/5")
    @DisplayName("新パスワードは半角英字・数字を含む8〜64文字だけ受け付ける")
    void passwordLengthAndCharacterBoundaries() {
        for (int length : new int[] {7, 8, 64, 65}) {
            String value = "a1" + "b".repeat(length - 2);
            assertThat(MemberProfileRules.validate(password(value, value)).isValid())
                .as("パスワード %s 文字", length).isEqualTo(length == 8 || length == 64);
        }
        for (String value : new String[] {"abcdefgh", "12345678", "!!!!!!!!"}) {
            assertThat(MemberProfileRules.validate(password(value, value)).isValid()).isFalse();
        }
    }

    @Test
    @Tag("S-26-003/D-15003/6")
    @DisplayName("全角英数字や空白を含む新パスワードを拒否し、境界記号を受け付ける")
    void passwordUnicodeAndSpaceBoundaries() {
        String max = "a1" + "b".repeat(62);
        for (String value : new String[] {"Ａ１".repeat(4), "Ａ１".repeat(32), " " + max + " ",
            "　" + max + "　", "a1bc defg"}) {
            assertThat(MemberProfileRules.validate(password(value, value)).isValid()).as(value).isFalse();
        }
        assertThat(MemberProfileRules.validate(password("!a1~!a1~", "!a1~!a1~")).isValid()).isTrue();
        assertThat(MemberProfileRules.validate(password(max, max)).isValid()).isTrue();
    }
}

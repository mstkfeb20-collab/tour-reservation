package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.code.Gender;
import com.example.domain.input.ErrorSummary;
import com.example.domain.member.MemberRegistrationRules;
import com.example.domain.member.MemberRegistrationRules.Result;
import com.example.domain.member.RegistrationInput;
import com.example.domain.message.MessageId;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("会員登録の入力の検査（S-21-001・S-22-001）")
class MemberRegistrationRulesTest {

    private static final String PASSWORD = "Passw0rd!";

    private static RegistrationInput valid() {
        return new RegistrationInput("山田", "太郎", "ヤマダ", "タロウ", "1980-01-31", "MALE", "100-0001",
            "東京都千代田区千代田1-1", "03-1234-5678", "taro@example.com", PASSWORD, PASSWORD, true, true);
    }

    private static Result validate(UnaryOperator<RegistrationInput> change) {
        return MemberRegistrationRules.validate(change.apply(valid()));
    }

    private static RegistrationInput withPassword(RegistrationInput in, String password) {
        return new RegistrationInput(in.lastName(), in.firstName(), in.lastNameKana(), in.firstNameKana(),
            in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(), password,
            password, in.agreeTerms(), in.agreePrivacy());
    }

    private static RegistrationInput withText(RegistrationInput in, String field, String value) {
        return switch (field) {
            case MemberRegistrationRules.LAST_NAME -> new RegistrationInput(value, in.firstName(),
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.FIRST_NAME -> new RegistrationInput(in.lastName(), value,
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.LAST_NAME_KANA -> new RegistrationInput(in.lastName(), in.firstName(),
                value, in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.FIRST_NAME_KANA -> new RegistrationInput(in.lastName(), in.firstName(),
                in.lastNameKana(), value, in.birthDate(), in.gender(), in.postalCode(), in.address(),
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.ADDRESS -> new RegistrationInput(in.lastName(), in.firstName(),
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), value,
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.POSTAL_CODE -> new RegistrationInput(in.lastName(), in.firstName(),
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), value, in.address(),
                in.phone(), in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.PHONE -> new RegistrationInput(in.lastName(), in.firstName(),
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
                value, in.email(), in.password(), in.passwordConfirm(), true, true);
            case MemberRegistrationRules.EMAIL -> new RegistrationInput(in.lastName(), in.firstName(),
                in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
                in.phone(), value, in.password(), in.passwordConfirm(), true, true);
            default -> throw new IllegalArgumentException(field);
        };
    }

    private static Result with(String field, String value) {
        return validate(in -> withText(in, field, value));
    }

    private static List<String> errorFields(Result result) {
        return result.errors().errors().stream().map(ErrorSummary.FieldError::fieldName).toList();
    }

    private static void assertRejectedOnly(Result result, String field) {
        assertThat(result.isValid()).isFalse();
        assertThat(errorFields(result)).containsExactly(field);
        assertThat(result.errors().errors().get(0).message()).isEqualTo(MessageId.E_00001);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/1")
    @Tag("S-12-001/D-03012/1")
    @DisplayName("必須項目と同意が揃った入力は受け付け、保存する形に正規化する")
    void acceptsCompleteInput() {
        Result result = MemberRegistrationRules.validate(valid());
        assertThat(result.isValid()).isTrue();
        assertThat(result.member().postalCode()).isEqualTo("1000001");
        assertThat(result.member().phone()).isEqualTo("0312345678");
        assertThat(result.member().gender()).isEqualTo(Gender.MALE);
        assertThat(result.member().birthDate()).hasToString("1980-01-31");
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/3")
    @Tag("S-26-001/D-15003/1")
    @DisplayName("パスワード確認の不一致・同意なし・形式不正を拒否する")
    void rejectsMismatchMissingConsentAndBadFormat() {
        Result mismatch = validate(in -> new RegistrationInput(in.lastName(), in.firstName(), in.lastNameKana(),
            in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
            PASSWORD, "Passw0rd?", true, true));
        assertRejectedOnly(mismatch, MemberRegistrationRules.PW_CONFIRM_FIELD);

        Result noConsent = validate(in -> new RegistrationInput(in.lastName(), in.firstName(), in.lastNameKana(),
            in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
            PASSWORD, PASSWORD, false, false));
        assertThat(errorFields(noConsent)).containsExactly(MemberRegistrationRules.AGREE_TERMS,
            MemberRegistrationRules.AGREE_PRIVACY);

        assertRejectedOnly(with(MemberRegistrationRules.EMAIL, "not-an-email"), MemberRegistrationRules.EMAIL);
        assertRejectedOnly(validate(in -> new RegistrationInput(in.lastName(), in.firstName(), in.lastNameKana(),
            in.firstNameKana(), "2024-02-30", in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
            PASSWORD, PASSWORD, true, true)), MemberRegistrationRules.BIRTH_DATE);
        assertRejectedOnly(validate(in -> new RegistrationInput(in.lastName(), in.firstName(), in.lastNameKana(),
            in.firstNameKana(), in.birthDate(), "OTHER", in.postalCode(), in.address(), in.phone(), in.email(),
            PASSWORD, PASSWORD, true, true)), MemberRegistrationRules.GENDER);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15003/1")
    @Tag("S-12-001/D-03005/1")
    @DisplayName("必須項目が空（空白だけを含む）なら項目ごとに拒否し、制御文字も拒否する")
    void rejectsBlankRequiredFields() {
        for (String field : List.of(MemberRegistrationRules.LAST_NAME, MemberRegistrationRules.FIRST_NAME,
            MemberRegistrationRules.LAST_NAME_KANA, MemberRegistrationRules.FIRST_NAME_KANA,
            MemberRegistrationRules.ADDRESS, MemberRegistrationRules.POSTAL_CODE, MemberRegistrationRules.PHONE,
            MemberRegistrationRules.EMAIL)) {
            assertRejectedOnly(with(field, ""), field);
            assertRejectedOnly(with(field, " \u3000"), field);
        }
        assertRejectedOnly(with(MemberRegistrationRules.LAST_NAME, "山\u0000田"), MemberRegistrationRules.LAST_NAME);
        assertRejectedOnly(with(MemberRegistrationRules.ADDRESS, "東京\n都"), MemberRegistrationRules.ADDRESS);
    }

    @Test
    @Tag("S-12-001/D-03005/1")
    @DisplayName("形式・必須の項目エラーを相関チェックのエラーより先に項目単位で返す")
    void reportsInputErrorsBeforeRelationErrors() {
        Result result = validate(in -> new RegistrationInput(" ", in.firstName(), in.lastNameKana(),
            in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(), in.phone(), in.email(),
            PASSWORD, "Other1234", true, true));

        assertThat(errorFields(result)).containsExactly(MemberRegistrationRules.LAST_NAME,
            MemberRegistrationRules.PW_CONFIRM_FIELD);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/4")
    @DisplayName("メールアドレスは前後の空白を除きドメイン部だけを小文字にそろえる")
    void normalizesEmail() {
        Result result = with(MemberRegistrationRules.EMAIL, "  Taro.Y@EXAMPLE.Com ");
        assertThat(result.member().email()).isEqualTo("Taro.Y@example.com");
    }

    @Test
    @Tag("S-12-001/D-03012/1")
    @DisplayName("通常の文字列は前後空白を除いて保存する")
    void stripsTextInput() {
        RegistrationInput in = valid();
        RegistrationInput padded = new RegistrationInput(" 山田　", " 太郎 ", " ヤマダ ", "タロウ ",
            in.birthDate(), in.gender(), in.postalCode(), " 東京都千代田区 ", in.phone(), in.email(),
            in.password(), in.passwordConfirm(), true, true);

        var member = MemberRegistrationRules.validate(padded).member();

        assertThat(member.lastName()).isEqualTo("山田");
        assertThat(member.firstName()).isEqualTo("太郎");
        assertThat(member.lastNameKana()).isEqualTo("ヤマダ");
        assertThat(member.address()).isEqualTo("東京都千代田区");
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/5")
    @Tag("S-12-001/D-03012/3")
    @DisplayName("郵便番号・電話番号は全角数字とハイフンの混在を受け付け、ハイフンなしの半角数字で保存する")
    void normalizesPostalCodeAndPhone() {
        Result result = validate(in -> withText(withText(in, MemberRegistrationRules.POSTAL_CODE, " １００－0001 "),
            MemberRegistrationRules.PHONE, " ０３-１２３４－5678 "));
        assertThat(result.member().postalCode()).isEqualTo("1000001");
        assertThat(result.member().phone()).isEqualTo("0312345678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"100 0001", "100_0001", "100ー0001", "１００〜0001", "100-000a", "1000001\n"})
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/5")
    @DisplayName("郵便番号に数字と指定ハイフン以外の文字があれば拒否する")
    void rejectsOtherCharactersInPostalCode(String postal) {
        assertRejectedOnly(with(MemberRegistrationRules.POSTAL_CODE, postal), MemberRegistrationRules.POSTAL_CODE);
        assertRejectedOnly(with(MemberRegistrationRules.PHONE, postal), MemberRegistrationRules.PHONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abcd1234", "ABCD1234", "a1b2c3d4", "Zz09!~Zz"})
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/6")
    @DisplayName("パスワードは半角英字と半角数字の双方を含む値を受け付ける")
    void acceptsLetterAndDigit(String password) {
        assertThat(MemberRegistrationRules.validate(withPassword(valid(), password)).isValid()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"abcdefgh", "ABCDEFGH", "12345678", "!!!!!!!!", "!@#$%^&*"})
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/6")
    @DisplayName("パスワードが英字のみ・数字のみ・どちらも含まない値は拒否する")
    void rejectsMissingLetterOrDigit(String password) {
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), password)),
            MemberRegistrationRules.PW_FIELD);
    }

    @ParameterizedTest
    @ValueSource(strings = {" Passw0rd1", "Passw0rd1 ", "Pass w0rd1", "\u3000Passw0rd1", "Passw0rd1\u3000",
        "Pass\u3000w0rd1", "Ｐassw0rd1", "Passw0rd１", "Passw0rdあ", "Passw0rd\u00e9", "Passw0rd\t1", "Passw0rd\u007f"})
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/7")
    @DisplayName("パスワードに空白・全角文字・0x21〜0x7E以外の文字があれば、前後空白を除いて受け付けることはせず拒否する")
    void rejectsCharactersOutsidePrintableAscii(String password) {
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), password)),
            MemberRegistrationRules.PW_FIELD);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15003/2")
    @DisplayName("氏名・住所は1〜最大文字数、メールは254文字までを受け付ける（前後空白除去後に数える）")
    void textLengthBoundaries() {
        for (String field : List.of(MemberRegistrationRules.LAST_NAME, MemberRegistrationRules.FIRST_NAME,
            MemberRegistrationRules.LAST_NAME_KANA, MemberRegistrationRules.FIRST_NAME_KANA)) {
            assertThat(with(field, "あ").isValid()).as(field + " 1").isTrue();
            assertThat(with(field, " " + "あ".repeat(50) + "\u3000").isValid()).as(field + " 50").isTrue();
            assertRejectedOnly(with(field, "あ".repeat(51)), field);
            assertRejectedOnly(with(field, " "), field);
        }
        assertThat(with(MemberRegistrationRules.ADDRESS, "あ").isValid()).isTrue();
        assertThat(with(MemberRegistrationRules.ADDRESS, "あ".repeat(255)).isValid()).isTrue();
        assertRejectedOnly(with(MemberRegistrationRules.ADDRESS, "あ".repeat(256)), MemberRegistrationRules.ADDRESS);
        assertThat(with(MemberRegistrationRules.ADDRESS, "😀".repeat(255)).isValid()).isTrue();

        assertThat(with(MemberRegistrationRules.EMAIL, "u".repeat(254 - 12) + "@example.com").isValid()).isTrue();
        assertRejectedOnly(with(MemberRegistrationRules.EMAIL, "u".repeat(255 - 12) + "@example.com"),
            MemberRegistrationRules.EMAIL);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15003/3")
    @DisplayName("郵便番号は正規化後7桁、電話番号は10〜11桁だけを受け付ける")
    void digitCountBoundaries() {
        for (int n = 5; n <= 9; n++) {
            assertThat(with(MemberRegistrationRules.POSTAL_CODE, "1".repeat(n)).isValid())
                .as("郵便番号 " + n).isEqualTo(n == 7);
        }
        assertThat(with(MemberRegistrationRules.POSTAL_CODE, "１－１１１－１１１").isValid()).isTrue();
        for (int n = 8; n <= 13; n++) {
            assertThat(with(MemberRegistrationRules.PHONE, "1".repeat(n)).isValid())
                .as("電話番号 " + n).isEqualTo(n == 10 || n == 11);
        }
        assertThat(with(MemberRegistrationRules.PHONE, "0-9-9-9-9-9-9-9-9-9").isValid()).isTrue();
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15003/4")
    @DisplayName("パスワードは8〜64文字だけを受け付ける")
    void passwordLengthBoundaries() {
        for (int n : new int[] {7, 8, 64, 65}) {
            String password = "a1" + "b".repeat(n - 2);
            assertThat(MemberRegistrationRules.validate(withPassword(valid(), password)).isValid())
                .as("長さ " + n).isEqualTo(n == 8 || n == 64);
        }
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15003/5")
    @DisplayName("全角英数字だけ・前後や途中に空白を足した値は拒否し、0x21と0x7Eの記号は受け付ける")
    void passwordCharacterBoundaries() {
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), "Ａ１".repeat(4))),
            MemberRegistrationRules.PW_FIELD);
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), "Ａ１".repeat(32))),
            MemberRegistrationRules.PW_FIELD);
        String core = "a1" + "b".repeat(60);
        assertThat(MemberRegistrationRules.validate(withPassword(valid(), core)).isValid()).isTrue();
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), " " + core + " ")),
            MemberRegistrationRules.PW_FIELD);
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), "\u3000" + core + "\u3000")),
            MemberRegistrationRules.PW_FIELD);
        assertRejectedOnly(MemberRegistrationRules.validate(withPassword(valid(), "a1bc defg")),
            MemberRegistrationRules.PW_FIELD);
        assertThat(MemberRegistrationRules.validate(withPassword(valid(), "a1!~bcde")).isValid()).isTrue();
        assertThat(MemberRegistrationRules.validate(withPassword(valid(), "!a1~!a1~")).isValid()).isTrue();
    }
}

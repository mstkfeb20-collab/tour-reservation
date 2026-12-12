package com.example.domain.member;

import com.example.domain.auth.NewPassword;
import com.example.domain.input.ErrorSummary;
import com.example.domain.input.ErrorSummary.FieldError;
import com.example.domain.message.MessageId;
import java.util.ArrayList;
import java.util.List;

/**
 * 会員登録の入力の検査と正規化（S-21-001/D-02005・D-02006・D-03001・D-03007、S-22-001/D-03012）。
 * 項目ごとに最初に見つかった誤りだけを返す。メールアドレスが登録済みかどうかは保存のときに確かめる。
 */
public final class MemberRegistrationRules {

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
    public static final String PW_FIELD = "password";
    public static final String PW_CONFIRM_FIELD = "passwordConfirm";
    public static final String AGREE_TERMS = "agreeTerms";
    public static final String AGREE_PRIVACY = "agreePrivacy";

    private MemberRegistrationRules() {
    }

    /** 検査の結果。誤りがなければ member が入り、あれば errors が入る。 */
    public record Result(NewMember member, ErrorSummary errors) {

        public boolean isValid() {
            return member != null;
        }
    }

    public static Result validate(RegistrationInput in) {
        var profile = MemberProfileRules.validateProfile(new MemberProfileInput(in.lastName(), in.firstName(),
            in.lastNameKana(), in.firstNameKana(), in.birthDate(), in.gender(), in.postalCode(), in.address(),
            in.phone(), in.email(), null, in.password(), in.passwordConfirm()));
        List<FieldError> errors = new ArrayList<>(profile.errors().errors());
        if (!NewPassword.isAcceptable(in.password())) {
            errors.add(error(PW_FIELD));
        } else if (!in.password().equals(in.passwordConfirm())) {
            errors.add(error(PW_CONFIRM_FIELD));
        }
        if (!in.agreeTerms()) {
            errors.add(error(AGREE_TERMS));
        }
        if (!in.agreePrivacy()) {
            errors.add(error(AGREE_PRIVACY));
        }
        if (!errors.isEmpty()) {
            return new Result(null, new ErrorSummary(errors));
        }
        return new Result(profile.member(), ErrorSummary.none());
    }

    /** 保存のときにメールアドレスが登録済みだったことを、該当項目のエラーにする。 */
    public static ErrorSummary emailAlreadyRegistered() {
        return new ErrorSummary(List.of(error(EMAIL)));
    }

    private static FieldError error(String field) {
        return new FieldError(field, MessageId.E_00001);
    }
}

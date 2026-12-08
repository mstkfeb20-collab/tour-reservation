package com.example.infrastructure.web.member;

import com.example.domain.member.NewMember;
import com.example.domain.member.RegistrationInput;

/** SC-04 の入力欄。欄の名前は {@code MemberRegistrationRules} の項目名と同じ。 */
public record MemberRegistrationForm(
    String lastName, String firstName, String lastNameKana, String firstNameKana, String birthDate, String gender,
    String postalCode, String address, String phone, String email, String password, String passwordConfirm,
    boolean agreeTerms, boolean agreePrivacy) {

    /** 登録済みメールで戻すときの入力し直し用。パスワードは空。 */
    static MemberRegistrationForm from(NewMember m) {
        return new MemberRegistrationForm(m.lastName(), m.firstName(), m.lastNameKana(), m.firstNameKana(),
            m.birthDate().toString(), m.gender().name(), m.postalCode(), m.address(), m.phone(), m.email(), "", "",
            true, true);
    }

    RegistrationInput toInput() {
        return new RegistrationInput(lastName, firstName, lastNameKana, firstNameKana, birthDate, gender,
            postalCode, address, phone, email, password, passwordConfirm, agreeTerms, agreePrivacy);
    }

    /** 入力し直しの画面に戻すときの値。パスワードは画面に出さない。 */
    MemberRegistrationForm withoutPasswords() {
        return new MemberRegistrationForm(lastName, firstName, lastNameKana, firstNameKana, birthDate, gender,
            postalCode, address, phone, email, "", "", agreeTerms, agreePrivacy);
    }
}

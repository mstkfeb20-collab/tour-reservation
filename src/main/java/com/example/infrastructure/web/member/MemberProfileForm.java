package com.example.infrastructure.web.member;

import com.example.domain.member.MemberProfileInput;
import com.example.domain.member.NewMember;

/** SC-12 の入力欄。パスワードは画面に再表示しない。 */
public record MemberProfileForm(
    String lastName, String firstName, String lastNameKana, String firstNameKana, String birthDate, String gender,
    String postalCode, String address, String phone, String email,
    String currentPassword, String password, String passwordConfirm) {

    static MemberProfileForm from(NewMember member) {
        return new MemberProfileForm(member.lastName(), member.firstName(), member.lastNameKana(),
            member.firstNameKana(), member.birthDate().toString(), member.gender().name(), member.postalCode(),
            member.address(), member.phone(), member.email(), "", "", "");
    }

    MemberProfileInput toInput() {
        return new MemberProfileInput(lastName, firstName, lastNameKana, firstNameKana, birthDate, gender,
            postalCode, address, phone, email, currentPassword, password, passwordConfirm);
    }

    MemberProfileForm withoutPasswords() {
        return new MemberProfileForm(lastName, firstName, lastNameKana, firstNameKana, birthDate, gender,
            postalCode, address, phone, email, "", "", "");
    }
}

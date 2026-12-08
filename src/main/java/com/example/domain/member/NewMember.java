package com.example.domain.member;

import com.example.domain.code.Gender;
import java.time.LocalDate;

/** 検査と正規化を終えた、保存する会員（パスワードは含まない。確認入力は保存しない：S-21-001/D-02006/1）。 */
public record NewMember(
    String lastName, String firstName, String lastNameKana, String firstNameKana, LocalDate birthDate, Gender gender,
    String postalCode, String address, String phone, String email) {
}

package com.example.domain.member;

/**
 * SC-04 会員登録の入力（画面から受け取ったままの文字列。S-22-001/D-01006/1）。項目がなければ null。
 * 検査と正規化は {@link MemberRegistrationRules} で行う。
 */
public record RegistrationInput(
    String lastName, String firstName, String lastNameKana, String firstNameKana, String birthDate, String gender,
    String postalCode, String address, String phone, String email, String password, String passwordConfirm,
    boolean agreeTerms, boolean agreePrivacy) {
}

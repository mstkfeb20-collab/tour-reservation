package com.example.domain.member;

/** Raw profile fields submitted by a member. */
public record MemberProfileInput(
    String lastName, String firstName, String lastNameKana, String firstNameKana, String birthDate, String gender,
    String postalCode, String address, String phone, String email,
    String currentPassword, String password, String passwordConfirm) {
}

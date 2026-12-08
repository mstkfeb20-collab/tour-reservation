package com.example.application.member;

import com.example.domain.member.NewMember;

/** 確認画面を待っている登録。パスワードはハッシュだけを持つ。 */
public record PendingRegistration(NewMember member, String passwordHash) {

    @Override
    public String toString() {
        return "PendingRegistration[member=" + member + "]";
    }
}

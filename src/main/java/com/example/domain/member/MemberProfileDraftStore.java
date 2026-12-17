package com.example.domain.member;

/** 会員プロフィール変更の確認待ちを条件付きで消費するポート。 */
public interface MemberProfileDraftStore {

    boolean consume(String sessionId, long memberId, String token);
}

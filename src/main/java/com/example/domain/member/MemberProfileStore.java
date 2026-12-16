package com.example.domain.member;

import java.util.Optional;

/** 会員プロフィールの参照・更新ポート。実装は infrastructure。 */
public interface MemberProfileStore {

    Optional<StoredMember> findById(long memberId);

    boolean lockForUpdate(long memberId);

    MemberProfileUpdate update(long memberId, NewMember profile, Optional<String> expectedPasswordHash,
                              Optional<String> newPasswordHash, String actor);

    enum MemberProfileUpdate {
        UPDATED,
        EMAIL_ALREADY_REGISTERED,
        PASSWORD_CHANGED,
        MEMBER_NOT_FOUND
    }
}

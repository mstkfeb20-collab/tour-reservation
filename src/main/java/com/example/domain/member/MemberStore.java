package com.example.domain.member;

import java.util.OptionalLong;

/** 会員の保存（実装は infrastructure）。トランザクション内で呼ぶ。 */
public interface MemberStore {

    /**
     * 会員を「有効」で作り、会員IDを返す（S-22-001/D-04004/1）。メールアドレスがすでに登録済みなら作らず空を返す。
     * 同時の登録でも、メールアドレスの一意制約により1件だけが作られる。
     */
    OptionalLong createIfEmailAbsent(NewMember member, String passwordHash, String actor);

    OptionalLong findMemberIdByEmail(String email);
}

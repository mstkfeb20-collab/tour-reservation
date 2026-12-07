package com.example.domain.session;

import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import java.time.Instant;
import java.util.Optional;

/** 共有セッションの保存（実装は infrastructure）。トランザクション内で呼ぶ。時刻はすべてDB時刻（clock_timestamp()）。 */
public interface SessionStore {

    /** セッションの行を FOR UPDATE でロックして読み、同じ時点のDB時刻を添える。行がなければ空。 */
    Optional<LockedSession> lockForRequest(String sessionHash);

    /** ACTIVE の新しいセッションを作る（作成時刻・最終活動時刻はDB時刻）。 */
    void create(String sessionHash, Long memberId, String actor);

    /** 最終活動時刻を更新する。保存値より新しい場合だけ。更新できたら true。 */
    boolean recordActivity(String sessionHash, Instant activityTime, String actor);

    /** ACTIVE のセッションを終了にする（終了時刻はDB時刻）。終了にできたら true。 */
    boolean end(String sessionHash, SessionEndReason reason, String actor);

    record LockedSession(String sessionHash, Long memberId, SessionStatus status, Instant lastActivityAt,
                         Instant createdAt, Instant dbNow) {
    }
}

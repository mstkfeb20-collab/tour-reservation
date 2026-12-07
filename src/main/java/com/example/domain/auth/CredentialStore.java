package com.example.domain.auth;

import java.time.Instant;
import java.util.Optional;

/** 認証に使う会員の保存（実装は infrastructure）。トランザクション内で呼ぶ。時刻はDB時刻。 */
public interface CredentialStore {

    /** メールアドレス（正規化済み）の会員行を FOR UPDATE でロックして読み、同じ時点のDB時刻を添える。同時の失敗回数更新は直列になる。 */
    Optional<Credential> lockByEmail(String normalizedEmail);

    /** 失敗回数を記録する。lockedUntil があればロック中にする。 */
    void recordFailure(long memberId, int failedCount, Instant lockedUntil, String actor);

    /** 失敗回数を0にし、ロックを解く（成功時・ロック満了時）。 */
    void clearFailures(long memberId, String actor);

    record Credential(long memberId, String passwordHash, int failedCount, Instant lockedUntil, Instant dbNow) {
    }
}

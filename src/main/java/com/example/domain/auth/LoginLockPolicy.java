package com.example.domain.auth;

import java.time.Duration;
import java.time.Instant;

/**
 * ログインのロック規則（S-14-001/D-11009/2）。連続5回失敗で15分間ロックし、ロック解除時に失敗回数を0へ戻す。
 * 時刻は呼び出し側がDB時刻を渡す。ロック満了ちょうどは解除済みとする。
 */
public final class LoginLockPolicy {

    public static final int MAX_FAILURES = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private LoginLockPolicy() {
    }

    public static boolean isLocked(Instant lockedUntil, Instant now) {
        return lockedUntil != null && now.isBefore(lockedUntil);
    }

    /** 失敗を1回数えた後の状態。lockedUntil は、この失敗でロックに入るときだけ入る。 */
    public static FailureState afterFailure(int failedCount, Instant now) {
        int count = failedCount + 1;
        return new FailureState(count, count >= MAX_FAILURES ? now.plus(LOCK_DURATION) : null);
    }

    public record FailureState(int failedCount, Instant lockedUntil) {
    }
}

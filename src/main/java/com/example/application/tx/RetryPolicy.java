package com.example.application.tx;

import java.time.Duration;

/** 再試行の回数と待ち時間（S-11-001/D-09005/2: 最大3回・指数バックオフ）。待ち時間は initialDelay × 2^(n-1)。 */
public record RetryPolicy(int maxRetries, Duration initialDelay) {

    public static final int MAX_RETRIES_LIMIT = 3;

    public RetryPolicy {
        if (maxRetries < 0 || maxRetries > MAX_RETRIES_LIMIT) {
            throw new IllegalArgumentException("再試行は0〜" + MAX_RETRIES_LIMIT + "回で指定してください");
        }
        if (initialDelay == null || initialDelay.isNegative() || initialDelay.isZero()) {
            throw new IllegalArgumentException("最初の待ち時間は正の長さで指定してください");
        }
    }

    /** n 回目（1始まり）の再試行の前の待ち時間 */
    public Duration delayBeforeRetry(int retryNumber) {
        return initialDelay.multipliedBy(1L << (retryNumber - 1));
    }
}

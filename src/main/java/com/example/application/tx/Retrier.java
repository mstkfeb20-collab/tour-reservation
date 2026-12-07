package com.example.application.tx;

import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 一時的な通信障害・DBデッドロックだけを再試行する（S-11-001/D-09005）。冪等な処理だけを渡すこと
 * （だから入口は runIdempotent のみ）。入力・業務エラーなど retryable でない例外は、そのまま投げる。
 * トランザクションの外から呼ぶ（デッドロックはトランザクションごとやり直す必要があるため）。
 */
public final class Retrier {

    private final RetryPolicy policy;
    private final Predicate<Throwable> retryable;
    private final Sleeper sleeper;
    private final TransactionBoundary tx;

    public Retrier(RetryPolicy policy, Predicate<Throwable> retryable, Sleeper sleeper, TransactionBoundary tx) {
        this.policy = policy;
        this.retryable = retryable;
        this.sleeper = sleeper;
        this.tx = tx;
    }

    public <T> T runIdempotent(Supplier<T> work) {
        tx.requireNoTransaction();
        int retries = 0;
        while (true) {
            try {
                return work.get();
            } catch (RuntimeException e) {
                if (retries >= policy.maxRetries() || !retryable.test(e)) {
                    throw e;
                }
                retries++;
                sleeper.sleep(policy.delayBeforeRetry(retries));
            }
        }
    }
}

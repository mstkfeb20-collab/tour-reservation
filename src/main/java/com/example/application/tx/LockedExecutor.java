package com.example.application.tx;

import com.example.domain.lock.LockSession;
import com.example.domain.lock.RowLocker;

/**
 * {@link LockedOperation} を実行する。変わっていたらロールバックして読み取りからやり直す（S-11-001/D-06007/2〜4）。
 * やり直しの回数は呼び出し側が決める（設計書に回数の決めがない）。トランザクションの外から呼ぶ。
 */
public final class LockedExecutor {

    private final TransactionBoundary tx;
    private final RowLocker locker;
    private final int maxAttempts;

    public LockedExecutor(TransactionBoundary tx, RowLocker locker, int maxAttempts) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("試行回数は1以上で指定してください");
        }
        this.tx = tx;
        this.locker = locker;
        this.maxAttempts = maxAttempts;
    }

    public <S, T> T execute(LockedOperation<S, T> operation) {
        tx.requireNoTransaction();
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return tx.required(() -> runOnce(operation));
            } catch (ChangedSinceReadException e) {
                // ロールバック済み。読み取りからやり直す
            }
        }
        throw new ConcurrentUpdateException(maxAttempts);
    }

    private <S, T> T runOnce(LockedOperation<S, T> operation) {
        S snapshot = operation.read();
        new LockSession(locker).lockAll(operation.keys(snapshot));
        if (!operation.unchanged(snapshot)) {
            throw new ChangedSinceReadException();
        }
        return operation.apply(snapshot);
    }

    private static final class ChangedSinceReadException extends RuntimeException {
        ChangedSinceReadException() {
            super("読み取り時から対象が変わりました", null, false, false);
        }
    }
}

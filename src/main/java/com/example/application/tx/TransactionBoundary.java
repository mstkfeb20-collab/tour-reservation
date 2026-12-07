package com.example.application.tx;

import java.util.function.Supplier;

/**
 * トランザクションの境界（S-11-001/D-06001・D-06009）。分離レベルは READ COMMITTED。
 * 外部への呼出しはトランザクションの外で行い（{@link #requireNoTransaction()}）、コミット後の処理は
 * {@link #afterCommit(Runnable)} に登録する。
 */
public interface TransactionBoundary {

    /** 実行中のトランザクションに加わる。なければ始める。例外ならロールバックする。 */
    <T> T required(Supplier<T> work);

    /** 常に新しいトランザクションで実行する。 */
    <T> T requiresNew(Supplier<T> work);

    /** トランザクション内でなければ例外にする（業務更新と同じトランザクションで作る処理の入口用）。 */
    void requireTransaction();

    /** トランザクション内なら例外にする（外部API呼出し・待ちを DB トランザクション内でしないため）。 */
    void requireNoTransaction();

    /** 現在のトランザクションがコミットされた後に実行する。ロールバックされれば実行しない。 */
    void afterCommit(Runnable action);
}

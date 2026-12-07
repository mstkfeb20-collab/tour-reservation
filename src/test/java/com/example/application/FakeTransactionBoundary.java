package com.example.application;

import com.example.application.tx.TransactionBoundary;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** テスト用のトランザクション境界。ロールバック時は commit 後の処理を捨てる。 */
public final class FakeTransactionBoundary implements TransactionBoundary {

    private boolean active;
    private List<Runnable> afterCommit = new ArrayList<>();
    public int committed;
    public int rolledBack;

    @Override
    public <T> T required(Supplier<T> work) {
        if (active) {
            return work.get();
        }
        return begin(work);
    }

    @Override
    public <T> T requiresNew(Supplier<T> work) {
        return begin(work);
    }

    private <T> T begin(Supplier<T> work) {
        boolean outer = active;
        List<Runnable> outerActions = afterCommit;
        active = true;
        afterCommit = new ArrayList<>();
        T result;
        try {
            result = work.get();
        } catch (RuntimeException e) {
            rolledBack++;
            active = outer;
            afterCommit = outerActions;
            throw e;
        }
        committed++;
        List<Runnable> actions = afterCommit;
        active = outer;
        afterCommit = outerActions;
        actions.forEach(Runnable::run);
        return result;
    }

    @Override
    public void requireTransaction() {
        if (!active) {
            throw new IllegalStateException("no tx");
        }
    }

    @Override
    public void requireNoTransaction() {
        if (active) {
            throw new IllegalStateException("tx active");
        }
    }

    @Override
    public void afterCommit(Runnable action) {
        requireTransaction();
        afterCommit.add(action);
    }

    public boolean isActive() {
        return active;
    }
}

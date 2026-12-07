package com.example.infrastructure.tx;

import com.example.application.tx.TransactionBoundary;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spring のトランザクション管理による境界（S-11-001/D-06001・D-06009・D-06010）。
 * 分離レベルは READ COMMITTED。新しく始めたトランザクションが slowThreshold を超えたら onSlow に知らせる。
 */
public final class SpringTransactionBoundary implements TransactionBoundary {

    private final TransactionTemplate required;
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate suspended;
    private final Duration slowThreshold;
    private final Consumer<Duration> onSlow;
    private final LongSupplier nanoTime;

    public SpringTransactionBoundary(PlatformTransactionManager manager, Duration slowThreshold,
                                     Consumer<Duration> onSlow, LongSupplier nanoTime) {
        this.required = template(manager, TransactionDefinition.PROPAGATION_REQUIRED);
        this.requiresNew = template(manager, TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.suspended = template(manager, TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
        this.slowThreshold = slowThreshold;
        this.onSlow = onSlow;
        this.nanoTime = nanoTime;
    }

    private static TransactionTemplate template(PlatformTransactionManager manager, int propagation) {
        TransactionTemplate template = new TransactionTemplate(manager);
        template.setPropagationBehavior(propagation);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return template;
    }

    @Override
    public <T> T required(Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return required.execute(status -> work.get());
        }
        return timed(required, work);
    }

    @Override
    public <T> T requiresNew(Supplier<T> work) {
        return timed(requiresNew, work);
    }

    private <T> T timed(TransactionTemplate template, Supplier<T> work) {
        long start = nanoTime.getAsLong();
        try {
            return template.execute(status -> work.get());
        } finally {
            Duration elapsed = Duration.ofNanos(nanoTime.getAsLong() - start);
            if (elapsed.compareTo(slowThreshold) > 0) {
                onSlow.accept(elapsed);
            }
        }
    }

    @Override
    public void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("トランザクションの中で呼んでください（業務更新と同じトランザクションで行う処理です）");
        }
    }

    @Override
    public void requireNoTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("DB トランザクションの外で呼んでください（外部呼出し・待ちをトランザクション内でしません）");
        }
    }

    @Override
    public void afterCommit(Runnable action) {
        requireTransaction();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // コミット済みのトランザクションに加わらないよう、いったん切り離して実行する
                suspended.executeWithoutResult(status -> action.run());
            }
        });
    }
}

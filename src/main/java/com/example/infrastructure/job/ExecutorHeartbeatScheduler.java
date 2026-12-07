package com.example.infrastructure.job;

import com.example.application.job.HeartbeatScheduler;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** 実行権の延長を別スレッドで定期に呼ぶ。1回の呼出しが例外でも、次の周期は止めない。 */
public final class ExecutorHeartbeatScheduler implements HeartbeatScheduler, AutoCloseable {

    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "job-heartbeat");
        thread.setDaemon(true);
        return thread;
    });

    @Override
    public Cancellable every(Duration period, Runnable task) {
        ScheduledFuture<?> future = executor.scheduleWithFixedDelay(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                // 延長の失敗は呼び出し側が実行権の状態に反映する。周期は止めない
            }
        }, period.toMillis(), period.toMillis(), TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}

package com.example.application.job;

import java.time.Duration;

/** 実行中に実行権を延長する定期の呼出し（テストで差し替えられるようにする）。 */
public interface HeartbeatScheduler {

    Cancellable every(Duration period, Runnable task);

    interface Cancellable {
        void cancel();
    }
}

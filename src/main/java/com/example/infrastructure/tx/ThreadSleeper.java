package com.example.infrastructure.tx;

import com.example.application.tx.Sleeper;
import java.time.Duration;

public final class ThreadSleeper implements Sleeper {

    @Override
    public void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("再試行の待ちが中断されました", e);
        }
    }
}

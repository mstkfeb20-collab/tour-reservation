package com.example.application.tx;

import java.time.Duration;

/** 再試行の待ち（テストで差し替えられるようにする）。 */
public interface Sleeper {

    void sleep(Duration duration);
}

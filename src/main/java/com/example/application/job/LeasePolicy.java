package com.example.application.job;

import java.time.Duration;

/** 実行権の期間（S-18-001/D-08009/3）。期限は5分、実行中は1分ごとに延長する。 */
public record LeasePolicy(Duration term, Duration heartbeat) {

    public static final LeasePolicy STANDARD = new LeasePolicy(Duration.ofMinutes(5), Duration.ofMinutes(1));

    public LeasePolicy {
        if (term == null || heartbeat == null || term.isZero() || term.isNegative()
            || heartbeat.isZero() || heartbeat.isNegative() || heartbeat.compareTo(term) >= 0) {
            throw new IllegalArgumentException("延長の間隔は、正の期限より短くしてください");
        }
    }
}

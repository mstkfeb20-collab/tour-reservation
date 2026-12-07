package com.example.application.outbound;

import java.time.Duration;

/**
 * 外への要求の自動再送の上限と間隔。値は設定から渡す（S-11-001/D-14008/1）。
 * maxResends は初回を除く再送の回数、interval は次の送信までに空ける最短の間隔。
 */
public record OutboundPolicy(int maxResends, Duration interval) {

    public OutboundPolicy {
        if (maxResends < 0) {
            throw new IllegalArgumentException("再送回数は0以上で指定してください");
        }
        if (interval == null || interval.isNegative() || interval.isZero()) {
            throw new IllegalArgumentException("再送の間隔は正の長さで指定してください");
        }
    }

    /** attemptCount 回目の送信が確かな失敗だったとき、まだ自動再送してよいか */
    public boolean mayResend(int attemptCount) {
        return attemptCount - 1 < maxResends;
    }
}

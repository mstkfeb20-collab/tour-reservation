package com.example.domain.money;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 円単位の取消料と返金額（S-17-001/D-04002）。 */
public final class CancellationAmounts {

    private CancellationAmounts() {
    }

    public static long fee(long price, BigDecimal rate) {
        if (price < 0 || rate == null || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("金額または料率が不正です");
        }
        return BigDecimal.valueOf(price).multiply(rate).setScale(0, RoundingMode.DOWN).longValueExact();
    }

    public static long refund(long paid, long fee) {
        if (paid < 0 || fee < 0) {
            throw new IllegalArgumentException("金額が不正です");
        }
        return paid <= fee ? 0 : paid - fee;
    }
}

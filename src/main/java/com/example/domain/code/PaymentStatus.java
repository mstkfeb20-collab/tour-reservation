package com.example.domain.code;

/** 支払状態（S-15-001/D-05005/3） */
public enum PaymentStatus implements Coded {
    UNPAID("未入金"), PAID("入金済"), NOT_REQUIRED("不要"), CLAIMED("請求"),
    PARTIALLY_REFUNDED("一部返金"), FULLY_REFUNDED("全額返金");

    private final String label;

    PaymentStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

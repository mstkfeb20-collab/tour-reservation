package com.example.domain.code;

/** 取消理由（S-15-001/D-05005/2） */
public enum CancelReason implements Coded {
    CUSTOMER_CANCEL("お客様の取消"), CANCEL_PAYMENT_EXPIRED("支払期限切れ"), CANCEL_TOUR_CANCELLED("催行中止");

    private final String label;

    CancelReason(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

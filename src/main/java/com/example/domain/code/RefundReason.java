package com.example.domain.code;

/** 返金理由（S-15-001/D-05005/9） */
public enum RefundReason implements Coded {
    OVERPAYMENT("過入金"), CANCELLATION("取消"), REFUND_TOUR_CANCELLED("催行中止"),
    REFUND_CANCELLED_DEPOSIT("取消済への入金"), REFUND_PAID_ACCOUNT_DEPOSIT("入金済の口座への追加入金"),
    AFTER_DEPARTURE_DEPOSIT("出発日後の入金"), REFUND_PARTIAL_PAYMENT_CANCEL("一部入金の取消"),
    REFUND_PARTIAL_PAYMENT_EXPIRED("一部入金の支払期限切れ");

    private final String label;

    RefundReason(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

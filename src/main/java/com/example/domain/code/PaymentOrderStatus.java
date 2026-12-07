package com.example.domain.code;

/** 決済注文の状態（S-15-001/D-05005/12） */
public enum PaymentOrderStatus implements Coded {
    PENDING("決済中"), SUCCEEDED("成功"), FAILED("失敗"), UNKNOWN("結果不明"), CANCELLED("全額取消済");

    private final String label;

    PaymentOrderStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

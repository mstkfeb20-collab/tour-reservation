package com.example.domain.code;

/** 返金の状態（S-15-001/D-05005/14） */
public enum RefundStatus implements Coded {
    PENDING("返金待ち"), REFUNDED("返金済"), HANDED_OVER("窓口対応へ引継ぎ");

    private final String label;

    RefundStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

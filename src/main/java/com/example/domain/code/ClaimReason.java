package com.example.domain.code;

/** 請求理由（S-15-001/D-05005/3・/10） */
public enum ClaimReason implements Coded {
    UNPAID_CANCEL("未入金の取消"), CLAIM_PAYMENT_EXPIRED("支払期限切れ"),
    CLAIM_PARTIAL_PAYMENT_CANCEL("一部入金の取消"), CLAIM_PARTIAL_PAYMENT_EXPIRED("一部入金の支払期限切れ");

    private final String label;

    ClaimReason(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

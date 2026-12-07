package com.example.domain.code;

/** 送信要求の種別（S-15-001/D-05005/15）。対象は種別ごとに返金ID・決済注文番号で持ち、メールは対象を持たない。 */
public enum OutboundRequestType implements Coded {
    MAIL("メール"), REFUND("カード返金"), FULL_CANCEL("予約不成立時の全額取消");

    private final String label;

    OutboundRequestType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

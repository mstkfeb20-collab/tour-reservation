package com.example.domain.code;

/** 送信要求の状態（S-15-001/D-05005/12） */
public enum OutboundRequestStatus implements Coded {
    PENDING("未送信"), SENDING("送信中"), UNKNOWN("結果不明"), RETRY("再送待ち"), DONE("完了"),
    STOPPED("上限到達で自動再送停止");

    private final String label;

    OutboundRequestStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

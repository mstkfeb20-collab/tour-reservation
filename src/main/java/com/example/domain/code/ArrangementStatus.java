package com.example.domain.code;

/** 手配連携の送信状態（S-15-001/D-05005/6） */
public enum ArrangementStatus implements Coded {
    UNSENT("未送信"), SENT("送信済"), RETRY("再送待ち"), FAILED("送信失敗（運用に連絡済）");

    private final String label;

    ArrangementStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

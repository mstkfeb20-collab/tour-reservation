package com.example.domain.code;

/** 共有セッションの状態（S-15-001/D-05005/12） */
public enum SessionStatus implements Coded {
    ACTIVE("有効"), ENDED("終了");

    private final String label;

    SessionStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

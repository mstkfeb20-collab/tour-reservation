package com.example.domain.code;

/** 会員の業務上の状態（S-15-001/D-05005/4）。退会・不明はDBに保存しない（S-20-001/D-05009/4）。 */
public enum MemberStatus implements Coded {
    ACTIVE("有効"), LOCKED("ロック中"), WITHDRAWN("退会"), UNKNOWN("不明");

    private final String label;

    MemberStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }

    @Override
    public boolean persisted() {
        return this != WITHDRAWN && this != UNKNOWN;
    }
}

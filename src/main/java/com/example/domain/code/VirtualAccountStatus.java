package com.example.domain.code;

/** 振込口座の割り当て状態（S-15-001/D-05005/8） */
public enum VirtualAccountStatus implements Coded {
    AVAILABLE("空き"), ASSIGNED("使用中"), REUSE_PENDING("使い回し待ち");

    private final String label;

    VirtualAccountStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

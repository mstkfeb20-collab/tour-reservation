package com.example.domain.code;

/** 手配連携の操作（S-15-001/D-05005/6） */
public enum ArrangementOperation implements Coded {
    ROSTER("名簿"), ADD("追加"), CANCEL("取消");

    private final String label;

    ArrangementOperation(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

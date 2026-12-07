package com.example.domain.code;

/** 帳票出力対象の状態（S-15-001/D-05005/12） */
public enum ReportOutputStatus implements Coded {
    OUTPUT("出力済");

    private final String label;

    ReportOutputStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

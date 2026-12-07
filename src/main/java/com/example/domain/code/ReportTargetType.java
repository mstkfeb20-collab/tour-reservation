package com.example.domain.code;

/** 帳票出力対象の種別（S-15-001/D-05005/16）。返金（REFUND）・請求（CLAIM）。 */
public enum ReportTargetType implements Coded {
    REFUND("返金"), CLAIM("請求");

    private final String label;

    ReportTargetType(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

package com.example.domain.code;

/** 帳票出力履歴の行の種別（S-15-001/D-05005/16）。出力（RUN）・出力対象（TARGET）。 */
public enum ReportOutputRowKind implements Coded {
    RUN("出力"), TARGET("出力対象");

    private final String label;

    ReportOutputRowKind(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

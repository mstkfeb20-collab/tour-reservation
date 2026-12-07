package com.example.domain.code;

/** ジョブ実行状態の行の種別（S-15-001/D-05005/16）。実行権（LEASE）・実行記録（RUN）。 */
public enum JobExecutionRowKind implements Coded {
    LEASE("実行権"), RUN("実行記録");

    private final String label;

    JobExecutionRowKind(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

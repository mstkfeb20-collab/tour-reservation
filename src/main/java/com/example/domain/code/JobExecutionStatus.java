package com.example.domain.code;

/** ジョブ実行の状態（S-15-001/D-05005/12） */
public enum JobExecutionStatus implements Coded {
    RUNNING("実行中"), SUCCEEDED("正常終了"), NEEDS_CHECK("業務データ要確認"), RETRYABLE("再実行可能な一時障害"),
    ABNORMAL("要運用対応の異常");

    private final String label;

    JobExecutionStatus(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

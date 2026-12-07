package com.example.domain.job;

import com.example.domain.code.JobExecutionStatus;

/** 終了コード（S-18-001/D-08013/1）。0=正常、1=業務データ要確認、2=再実行可能な一時障害、3=要運用対応の異常。 */
public enum JobExitCode {
    NORMAL(0), NEEDS_CHECK(1), RETRYABLE(2), ABNORMAL(3);

    private final int value;

    JobExitCode(int value) {
        this.value = value;
    }

    public int value() {
        return value;
    }

    /** 終わった実行の状態に対応する終了コード（S-16-016/D-05015/2）。実行中は終了コードを持たない。 */
    public static JobExitCode of(JobExecutionStatus status) {
        return switch (status) {
            case SUCCEEDED -> NORMAL;
            case NEEDS_CHECK -> NEEDS_CHECK;
            case RETRYABLE -> RETRYABLE;
            case ABNORMAL -> ABNORMAL;
            case RUNNING -> throw new IllegalArgumentException("実行中の状態には終了コードがありません");
        };
    }
}

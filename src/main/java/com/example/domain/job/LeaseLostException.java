package com.example.domain.job;

/** 実行権の所有者・世代が違う、または期限が切れた。新たな処理を始めず終了する（S-18-001/D-08009/3）。 */
public class LeaseLostException extends RuntimeException {

    public LeaseLostException(JobLease lease) {
        super("実行権を失いました: " + lease.jobId() + " 世代" + lease.generation());
    }
}

package com.example.domain.job;

/** 取得した実行権（所有者と世代）。期限はDBが持ち、延長・解放・確認のたびにDB時刻で判定する（S-18-001/D-08009/2）。 */
public record JobLease(JobId jobId, String owner, long generation) {

    public JobLease {
        if (jobId == null || owner == null || owner.isBlank()) {
            throw new IllegalArgumentException("ジョブIDと所有者が必要です");
        }
    }
}

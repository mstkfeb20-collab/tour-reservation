package com.example.domain.job;

import com.example.domain.code.JobExecutionStatus;
import java.time.LocalDate;

/** 業務日付別の実行記録（S-16-016/D-05001/1）。再開点はJSON文字列、削除件数はJ160の累計。 */
public record RunRecord(long id, JobId jobId, LocalDate businessDate, int runNo, JobExecutionStatus status,
                        String resumePoint, int deletedCount) {
}

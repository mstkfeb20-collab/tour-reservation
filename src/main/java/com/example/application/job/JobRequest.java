package com.example.application.job;

import com.example.domain.job.JobId;
import java.time.LocalDate;

/**
 * ジョブの起動の求め。定期起動は業務日付を実行開始時に決める（S-18-001/D-08014/1）。
 * 手動の再実行は、元の業務日付を必ず指定する（現在日付の新規実行と混同しない。S-18-001/D-08014/2）。
 */
public record JobRequest(JobId jobId, Trigger trigger, LocalDate rerunBusinessDate) {

    public enum Trigger { SCHEDULED, MANUAL_RERUN }

    public JobRequest {
        if (jobId == null || trigger == null) {
            throw new IllegalArgumentException("ジョブIDと起動の種類が必要です");
        }
        if ((trigger == Trigger.MANUAL_RERUN) != (rerunBusinessDate != null)) {
            throw new IllegalArgumentException("再実行のときだけ、元の業務日付を指定します");
        }
    }

    public static JobRequest scheduled(JobId jobId) {
        return new JobRequest(jobId, Trigger.SCHEDULED, null);
    }

    public static JobRequest rerun(JobId jobId, LocalDate businessDate) {
        return new JobRequest(jobId, Trigger.MANUAL_RERUN, businessDate);
    }

    /** コマンドラインの値から作る。rerunDate が空なら定期起動。不正な値は IllegalArgumentException。 */
    public static JobRequest parse(String jobId, String rerunDate) {
        if (jobId == null || jobId.isBlank()) {
            throw new IllegalArgumentException("起動するジョブIDを --job で指定してください");
        }
        JobId job;
        try {
            job = JobId.valueOf(jobId);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("ジョブIDが不正です（J110〜J170）", e);
        }
        if (rerunDate == null || rerunDate.isBlank()) {
            return scheduled(job);
        }
        try {
            return rerun(job, LocalDate.parse(rerunDate));
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("元の業務日付は yyyy-MM-dd で指定してください", e);
        }
    }
}

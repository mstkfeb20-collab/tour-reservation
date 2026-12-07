package com.example.application.job;

import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;

/** ジョブ1つの業務処理（個々のジョブの issue で作る）。実行権・実行記録・終了コードは {@link JobRunner} が受け持つ。 */
public interface JobBody {

    JobId jobId();

    /** 処理して、終わりの状態（RUNNING 以外）を返す。例外は再実行可能な一時障害か異常として記録される。 */
    JobExecutionStatus run(JobContext context);
}

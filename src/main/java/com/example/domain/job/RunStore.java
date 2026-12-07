package com.example.domain.job;

import com.example.domain.code.JobExecutionStatus;
import java.time.LocalDate;
import java.util.Optional;

/** ジョブの実行記録（ジョブID・元の業務日付・実行回数・状態・再開点。S-18-001/D-08014/2）。更新は呼び出し側のトランザクション内。 */
public interface RunStore {

    /** 同じ業務日付の最新の実行（実行回数が最大）。 */
    Optional<RunRecord> latest(JobId jobId, LocalDate businessDate);

    /** 同じ業務日付で最新の実行が実行中か再実行可能な一時障害のもの（業務日付の新しいほう）。定期起動が引き継ぐ。 */
    Optional<RunRecord> latestResumable(JobId jobId);

    boolean hasSucceeded(JobId jobId, LocalDate businessDate);

    /** 実行回数 runNo の実行を RUNNING で作る。同じ（ジョブID・業務日付・実行回数）があれば一意制約で失敗する。 */
    RunRecord start(JobId jobId, LocalDate businessDate, int runNo, String resumePoint, int deletedCount,
                    String actor);

    /** 引き継がれた実行を再実行可能な状態（完了日時なし）にする。 */
    void markTakenOver(long id, String actor);

    void saveProgress(long id, String resumePoint, int deletedCount, String actor);

    /** 終わらせる。完了日時はDB時刻。status は RUNNING 以外。 */
    void finish(long id, JobExecutionStatus status, String actor);
}

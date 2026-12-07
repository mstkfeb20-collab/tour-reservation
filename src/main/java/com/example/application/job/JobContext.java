package com.example.application.job;

import com.example.domain.job.JobId;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * ジョブの処理に渡す、実行中の1回分の文脈。DBを更新する処理は必ず {@link #inTransaction} の中で行い、
 * 外部の待ち（送信・ファイル待ち）は外で行う（実行権の行ロックを待ちの間保持しないため。S-18-001/D-08009/6）。
 */
public interface JobContext {

    JobId jobId();

    /** 元の業務日付。日付をまたぐ再実行でも変わらない。後続ジョブにも同じ日付を渡す。 */
    LocalDate businessDate();

    int runNo();

    /** 定期起動か（手動の再実行は false）。 */
    boolean scheduled();

    /** 引き継いだ再開点（JSON）。最初からなら空。 */
    Optional<String> resumePoint();

    /** 引き継いだ削除件数（J160の累計）。 */
    int deletedCount();

    /** 実行権が有効なことをDBで確かめる。失えば例外で、新たな処理を始めず終了する（S-18-001/D-08009/3）。 */
    void ensureActive();

    /** 実行権の行をロックし、所有者・世代・期限を確かめてから work を同じトランザクションで実行する（S-18-001/D-08009/6）。 */
    <T> T inTransaction(Supplier<T> work);

    /** 再開点と削除件数を保存する。{@link #inTransaction} の中で、業務更新と同じ commit にする。 */
    void saveProgress(String resumePoint, int deletedCount);

    default void checkpoint(String resumePoint, int deletedCount) {
        inTransaction(() -> {
            saveProgress(resumePoint, deletedCount);
            return null;
        });
    }
}

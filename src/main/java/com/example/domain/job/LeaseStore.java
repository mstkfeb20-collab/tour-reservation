package com.example.domain.job;

import java.time.Duration;

/**
 * ジョブIDごとの実行権（S-18-001/D-08009）。期限・所有者・世代はDBで持ち、判定はすべて対象行をロックした後のDB時刻で行う。
 * 取得・延長・解放は短い独自のトランザクションで行う。DBの障害は例外のまま投げる（取得・延長したとみなさない）。
 */
public interface LeaseStore {

    /** 実行権がなければ作り、解放済みか期限切れなら引き継ぐ（世代を増やす）。有効な他者の実行権があれば HELD。 */
    LeaseAcquisition acquire(JobId jobId, String owner, Duration term, String actor);

    /** 所有者と世代が一致し、かつ期限前のときだけ、DB時刻から term 先まで延ばす。 */
    boolean extend(JobLease lease, Duration term, String actor);

    /** 延長と同じ条件のときだけ解放する（行と世代は残す）。旧実行が新実行の実行権を消さない。 */
    boolean release(JobLease lease, String actor);

    /** 別の実行権が有効に残っているか（競合後の再確認）。 */
    boolean isHeldByOther(JobId jobId);

    /** 呼び出し側のトランザクション内で行をロックし、有効でなければ {@link LeaseLostException}。業務更新と同じ tx で呼ぶ。 */
    void requireValid(JobLease lease);
}

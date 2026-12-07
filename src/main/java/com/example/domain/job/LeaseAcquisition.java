package com.example.domain.job;

/**
 * 実行権の取得結果。HELD は別の有効な実行権がある。CONTENDED は競合で取得を決められなかった
 * （呼び出し側が改めて状態を確かめる。S-18-001/D-08009/8）。
 */
public record LeaseAcquisition(Outcome outcome, JobLease lease) {

    public enum Outcome { ACQUIRED, HELD, CONTENDED }

    public LeaseAcquisition {
        if ((outcome == Outcome.ACQUIRED) != (lease != null)) {
            throw new IllegalArgumentException("取得できたときだけ実行権を持ちます");
        }
    }

    public static LeaseAcquisition acquired(JobLease lease) {
        return new LeaseAcquisition(Outcome.ACQUIRED, lease);
    }

    public static LeaseAcquisition held() {
        return new LeaseAcquisition(Outcome.HELD, null);
    }

    public static LeaseAcquisition contended() {
        return new LeaseAcquisition(Outcome.CONTENDED, null);
    }
}

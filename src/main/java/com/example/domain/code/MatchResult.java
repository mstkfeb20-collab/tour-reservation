package com.example.domain.code;

/** 入金突合結果（S-15-001/D-05005/5・/17）。取消・訂正は帳票だけに使い、入金明細には保存しない。 */
public enum MatchResult implements Coded {
    MATCHED("一致"), OVERPAID("過入金"), UNDERPAID("金額不足"),
    MATCH_PAID_ACCOUNT_DEPOSIT("入金済の口座への入金"), MATCH_CANCELLED_DEPOSIT("取消済への入金"),
    UNASSIGNED_ACCOUNT("割り当てのない口座"), REASSIGNMENT_DAY_DEPOSIT("再割当日と同日の入金"),
    BANK_CORRECTION("取消・訂正の明細") {
        @Override
        public boolean persisted() {
            return false;
        }
    };

    private final String label;

    MatchResult(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }

    public boolean isMismatch() {
        return this == UNDERPAID || this == UNASSIGNED_ACCOUNT || this == REASSIGNMENT_DAY_DEPOSIT
            || this == BANK_CORRECTION;
    }
}

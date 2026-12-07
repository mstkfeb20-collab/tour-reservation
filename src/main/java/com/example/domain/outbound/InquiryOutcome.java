package com.example.domain.outbound;

/** 結果不明の要求について、相手への照会または運用確認で分かった結果（S-11-001/D-06001/3）。 */
public enum InquiryOutcome {
    /** 相手が受け付けていたと確認できた */
    CONFIRMED_ACCEPTED,
    /** 相手が受け付けていないと確認できた。再送してよい */
    CONFIRMED_NOT_ACCEPTED,
    /** 確認できない。結果不明のまま保留する */
    STILL_UNKNOWN
}

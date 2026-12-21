package com.example.domain.log;

/** 監視対象のイベント（S-13-001/D-10008/1）。ログのイベントIDにこの値を使うと、監視はIDで拾える。 */
public enum MonitoredEvent {
    AUTH_FAILURE("認証失敗", LogLevel.WARN),
    EXTERNAL_IF_CONSECUTIVE_FAILURE("外部IF連続失敗", LogLevel.ERROR),
    JOB_ABNORMAL("ジョブ異常", LogLevel.ERROR),
    DEPOSIT_MISMATCH("取込不一致", LogLevel.WARN),
    BANK_CALENDAR_MISSING("銀行休業日暦の未投入", LogLevel.WARN),
    RESPONSE_TIME_EXCEEDED("応答時間超過", LogLevel.WARN);

    private final String label;
    private final LogLevel level;

    MonitoredEvent(String label, LogLevel level) {
        this.label = label;
        this.level = level;
    }

    public String label() {
        return label;
    }

    public LogLevel level() {
        return level;
    }
}

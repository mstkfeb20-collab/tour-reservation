package com.example.domain.log;

/** ログレベル（S-13-001/D-10003/1）。ERROR=処理失敗、WARN=再試行・不一致など要対応、INFO=業務イベント、DEBUG=開発時情報。 */
public enum LogLevel {
    ERROR, WARN, INFO, DEBUG
}

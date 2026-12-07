package com.example.application.log;

import com.example.domain.log.LogLevel;

/** ログの出力先（実装は infrastructure。標準出力ではなく共通ロガーに流す）。 */
public interface LogSink {

    void write(LogLevel level, String line);
}

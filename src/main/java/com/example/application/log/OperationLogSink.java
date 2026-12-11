package com.example.application.log;

/** 操作ログの出力先（実装は infrastructure）。 */
public interface OperationLogSink {

    void write(String line);
}

package com.example.application.log;

/** 操作ログを永続化できず、監査が必要な更新を完了できない場合に使う。 */
public final class OperationLogWriteException extends RuntimeException {

    public OperationLogWriteException() {
        super("操作ログを記録できませんでした");
    }
}

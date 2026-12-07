package com.example.application.tx;

/** 一時的な通信障害（再試行してよいエラー。S-11-001/D-09005/1）。入力・業務エラーには使わない。 */
public class TransientFailureException extends RuntimeException {

    public TransientFailureException(String message, Throwable cause) {
        super(message, cause);
    }
}

package com.example.application.job;

/** DB障害などで実行権の所有・期限を確認できない。取得・延長したとみなさず、新たな副作用を始めない（S-18-001/D-08009/5）。 */
public class LeaseUnconfirmedException extends RuntimeException {

    public LeaseUnconfirmedException(Throwable cause) {
        super("実行権の所有・期限を確認できません", cause);
    }
}

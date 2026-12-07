package com.example.domain.code;

/** セッション終了理由（S-15-001/D-05005/13） */
public enum SessionEndReason implements Coded {
    IDLE_TIMEOUT("無操作タイムアウト"), ABSOLUTE_TIMEOUT("絶対期限切れ"), LOGOUT("ログアウト"),
    WITHDRAWAL("退会"), BROWSER_CLOSED("ブラウザ終了");

    private final String label;

    SessionEndReason(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}

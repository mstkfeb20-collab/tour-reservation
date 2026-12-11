package com.example.domain.lock;

/** 共通のロック順に反する取得（S-11-001/D-06007/1。逆順の取得はデッドロックの元）。 */
public class LockOrderViolationException extends IllegalStateException {

    public LockOrderViolationException(LockKey previous, LockKey requested) {
        super("ロック順に反します。直前に " + previous + " をロック済みで、" + requested
            + " は共通順（会員→出発日→セッション→仮押さえ→決済注文→予約→支払→振込口座→受付トークン、同種はID昇順）で先の行です");
    }
}

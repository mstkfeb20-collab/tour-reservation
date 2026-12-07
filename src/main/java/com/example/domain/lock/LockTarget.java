package com.example.domain.lock;

/** ロックする行の種類。宣言の順が共通のロック順（S-11-001/D-06007/1: 会員→出発日→仮押さえ→予約→支払→振込口座）。 */
public enum LockTarget {
    MEMBER, DEPARTURE, HOLD, RESERVATION, PAYMENT, VIRTUAL_ACCOUNT
}

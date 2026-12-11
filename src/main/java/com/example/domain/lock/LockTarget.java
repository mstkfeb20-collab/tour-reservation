package com.example.domain.lock;

/** ロックする行の種類。宣言の順が共通のロック順（S-11-001/D-06007/6）。 */
public enum LockTarget {
    MEMBER, DEPARTURE, SESSION, HOLD, RESERVATION, PAYMENT, VIRTUAL_ACCOUNT, RECEPTION_TOKEN
}

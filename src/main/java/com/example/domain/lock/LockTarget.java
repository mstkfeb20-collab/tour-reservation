package com.example.domain.lock;

/** ロックする行の種類。宣言の順が共通のロック順（S-11-001/D-06007/7）。 */
public enum LockTarget {
    MEMBER, DEPARTURE, SESSION, HOLD, PAYMENT_ORDER, RESERVATION, PAYMENT, VIRTUAL_ACCOUNT, RECEPTION_TOKEN
}

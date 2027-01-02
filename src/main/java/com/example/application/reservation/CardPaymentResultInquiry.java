package com.example.application.reservation;

/** 決済結果を照会し、結果に応じた予約・仮押さえの更新を行う。 */
public interface CardPaymentResultInquiry {

    ReservationConfirmationResult inquireAndHandle(String paymentOrderNo);
}

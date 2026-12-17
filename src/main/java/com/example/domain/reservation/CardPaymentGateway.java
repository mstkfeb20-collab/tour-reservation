package com.example.domain.reservation;

/** IF-31決済代行APIのポート。 */
public interface CardPaymentGateway {

    Result charge(String paymentOrderNo, int amount, String currency, String token);

    Result inquire(String paymentOrderNo);

    Result cancel(String paymentOrderNo, String cardPaymentNo, int amount);

    record Result(Status status, String cardPaymentNo, String errorCode) {
        public Result {
            if (status == null) {
                throw new IllegalArgumentException("決済結果がありません");
            }
        }
    }

    enum Status {
        SUCCEEDED, FAILED, UNKNOWN, CANCELLED
    }
}

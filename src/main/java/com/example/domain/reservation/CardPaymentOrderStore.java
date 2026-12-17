package com.example.domain.reservation;

import com.example.domain.code.PaymentOrderStatus;
import java.time.Instant;
import java.util.Optional;

/** カード決済注文の永続化ポート。 */
public interface CardPaymentOrderStore {

    Optional<Order> find(String paymentOrderNo);

    Optional<Order> latestForHold(long reservationHoldId);

    int countByOperationKey(String operationKey);

    boolean create(Order order, String actor);

    boolean updateResult(String paymentOrderNo, PaymentOrderStatus status, String cardPaymentNo,
                        Long reservationId, Instant settledAt, String actor);

    record Order(String paymentOrderNo, String operationKey, Long reservationHoldId, Long reservationId,
                 int amount, PaymentOrderStatus status, String cardPaymentNo, String reservationInput,
                 String reservationNo) {
    }
}

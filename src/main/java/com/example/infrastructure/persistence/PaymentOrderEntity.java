package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.PaymentOrderStatus;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 決済注文（S-16-013）。予約成立前から存在する。主キーの注文番号はシステムが採番する。決済トークンは保持しない。 */
@Entity
@Table(name = "payment_order")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PaymentOrderEntity {

    @Id
    private String paymentOrderNo;
    private String operationKey;
    private Long reservationHoldId;
    private Long reservationId;
    private Integer amount;
    @Builder.Default
    private String status = PaymentOrderStatus.PENDING.code();
    private String cardPaymentNo;
    @JdbcTypeCode(SqlTypes.JSON)
    private String reservationInput;
    private Instant settledAt;
    @Embedded
    private Audit audit;
}

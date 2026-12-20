package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.RefundStatus;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 返金（S-16-007）。返金額の合計が入金額を超えないことは複数行にまたがるため、DDL ではなく実装で守る。 */
@Entity
@Table(name = "refund")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RefundEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long refundId;
    private Long paymentId;
    private Integer amount;
    private String reason;
    @Builder.Default
    private String status = RefundStatus.PENDING.code();
    private Instant completedAt;
    @Embedded
    private Audit audit;
}

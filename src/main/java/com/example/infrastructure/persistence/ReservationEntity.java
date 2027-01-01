package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.ReservationStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 予約（S-16-004）。予約時点の代表者連絡先・旅行代金を保持する。 */
@Entity
@Table(name = "reservation")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReservationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long reservationId;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String reservationNo;
    private Long memberId;
    private Long departureId;
    private Short adultCount;
    private Short childCount;
    private Short infantCount;
    private Integer totalPrice;
    private Integer exclusivePrice;
    private Integer taxAmount;
    private BigDecimal taxRate;
    @Builder.Default
    private String status = ReservationStatus.RESERVED.code();
    private String cancelReason;
    private Integer cancelFee;
    private Instant cancelledAt;
    private String cancelledBy;
    private String contactPhone;
    private String contactEmail;
    private String paymentMethod;
    private LocalDate paymentDueDate;
    @Embedded
    private Audit audit;
}

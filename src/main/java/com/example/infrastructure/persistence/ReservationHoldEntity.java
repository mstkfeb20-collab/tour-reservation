package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.HoldStatus;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 仮押さえ（S-16-012）。有効な仮押さえは会員につき1件。 */
@Entity
@Table(name = "reservation_hold")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReservationHoldEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long reservationHoldId;
    private Long memberId;
    private Long departureId;
    private Short adultSeats;
    private Short childSeats;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String sessionHash;
    @Builder.Default
    private String status = HoldStatus.ACTIVE.code();
    private boolean inPayment;
    @Builder.Default
    private Instant heldAt = Instant.now();
    private Instant expiresAt;
    private Instant endedAt;
    @Embedded
    private Audit audit;
}

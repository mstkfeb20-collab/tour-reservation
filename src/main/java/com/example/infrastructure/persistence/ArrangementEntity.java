package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.ArrangementStatus;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 手配連携（S-16-010）。後続連携から先行連携を指す列で、名簿と対象予約の対応を表す。 */
@Entity
@Table(name = "arrangement")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ArrangementEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long arrangementId;
    private UUID arrangementNo;
    private Long departureId;
    private Long reservationId;
    private String operation;
    private Long precedingArrangementId;
    @Builder.Default
    private String status = ArrangementStatus.UNSENT.code();
    @Builder.Default
    private Short attemptCount = 0;
    private Instant nextAttemptAt;
    private Instant lastSentAt;
    private Instant occurredAt;
    @Embedded
    private Audit audit;
}

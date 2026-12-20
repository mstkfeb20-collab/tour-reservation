package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.DepartureStatus;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 出発日（S-16-003）。保持期間の経過後、予約等とともに削除する。 */
@Entity
@Table(name = "departure")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DepartureEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long departureId;
    private Long tourId;
    private LocalDate departureDate;
    private Short capacity;
    private Short remainingSeats;
    private Integer adultPrice;
    private Integer childPrice;
    private Short minParticipants;
    @Builder.Default
    private String status = DepartureStatus.RECRUITING.code();
    @Embedded
    private Audit audit;
}

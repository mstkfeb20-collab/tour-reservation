package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 銀行休業日（S-16-018）。主キーは休業日。削除しない。 */
@Entity
@Table(name = "bank_holiday")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BankHolidayEntity {

    @Id
    private LocalDate holidayDate;
    private String holidayName;
    @Embedded
    private Audit audit;
}

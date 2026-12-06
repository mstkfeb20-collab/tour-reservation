package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 入金明細（S-16-009）。項目は IF-11。 */
@Entity
@Table(name = "bank_deposit")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BankDepositEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long bankDepositId;
    private String inquiryNo;
    private LocalDate depositDate;
    private String accountNumber;
    private Long virtualAccountId;
    private Long amount;
    private String remitterName;
    private String matchResult;
    private Long reservationId;
    private String importJobId;
    @Embedded
    private Audit audit;
}

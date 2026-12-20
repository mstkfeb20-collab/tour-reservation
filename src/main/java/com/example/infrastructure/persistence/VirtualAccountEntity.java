package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.VirtualAccountStatus;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 振込口座（S-16-011）。銀行から払い出された番号を投入し、割り当て状態は本システムが更新する。 */
@Entity
@Table(name = "virtual_account")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class VirtualAccountEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long virtualAccountId;
    private String accountNumber;
    @Builder.Default
    private String status = VirtualAccountStatus.AVAILABLE.code();
    private Long reservationId;
    private LocalDate releasedOn;
    @Embedded
    private Audit audit;
}

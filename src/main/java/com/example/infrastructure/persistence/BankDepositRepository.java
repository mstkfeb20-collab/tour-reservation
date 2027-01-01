package com.example.infrastructure.persistence;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankDepositRepository extends JpaRepository<BankDepositEntity, Long> {

    Optional<BankDepositEntity> findByDepositDateAndAccountNumberAndInquiryNo(
        LocalDate depositDate, String accountNumber, String inquiryNo);
}

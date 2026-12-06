package com.example.infrastructure.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VirtualAccountRepository extends JpaRepository<VirtualAccountEntity, Long> {

    Optional<VirtualAccountEntity> findByAccountNumber(String accountNumber);
}

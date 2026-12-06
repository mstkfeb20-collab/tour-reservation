package com.example.infrastructure.persistence;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrderEntity, String> {

    List<PaymentOrderEntity> findByOperationKey(String operationKey);
}

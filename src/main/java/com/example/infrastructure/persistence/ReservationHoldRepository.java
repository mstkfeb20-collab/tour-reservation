package com.example.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReservationHoldRepository extends JpaRepository<ReservationHoldEntity, Long> {
}

package com.example.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DepartureRepository extends JpaRepository<DepartureEntity, Long> {
}

package com.example.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReportOutputRepository extends JpaRepository<ReportOutputEntity, Long> {
}

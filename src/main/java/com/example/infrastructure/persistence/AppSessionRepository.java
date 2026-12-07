package com.example.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AppSessionRepository extends JpaRepository<AppSessionEntity, String> {
}

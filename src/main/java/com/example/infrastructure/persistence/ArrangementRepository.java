package com.example.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ArrangementRepository extends JpaRepository<ArrangementEntity, Long> {

    Optional<ArrangementEntity> findByArrangementNo(UUID arrangementNo);
}

package com.example.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountAssignmentRepository extends JpaRepository<AccountAssignmentEntity, Long> {
}

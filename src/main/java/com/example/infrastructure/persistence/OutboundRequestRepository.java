package com.example.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboundRequestRepository extends JpaRepository<OutboundRequestEntity, UUID> {

    Optional<OutboundRequestEntity> findByRequestKey(String requestKey);
}

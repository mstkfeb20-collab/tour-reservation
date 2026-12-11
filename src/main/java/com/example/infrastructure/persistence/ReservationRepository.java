package com.example.infrastructure.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReservationRepository extends JpaRepository<ReservationEntity, Long> {

    @Query("select r from ReservationEntity r where r.reservationNo = :number and r.memberId = :memberId")
    Optional<ReservationEntity> findByReservationNoAndMemberId(
        @Param("number") String reservationNo, @Param("memberId") Long memberId);
}

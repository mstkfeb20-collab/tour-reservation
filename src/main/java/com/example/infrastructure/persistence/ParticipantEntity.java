package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 参加者（S-16-005）。予約1件につき最大18人。 */
@Entity
@Table(name = "participant")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ParticipantEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long participantId;
    private Long reservationId;
    private Short displayOrder;
    private String lastName;
    private String firstName;
    private String lastNameKana;
    private String firstNameKana;
    private String gender;
    private LocalDate birthDate;
    private String participantType;
    @Embedded
    private Audit audit;
}

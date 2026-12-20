package com.example.infrastructure.persistence;

import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import com.example.domain.code.MemberStatus;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 会員（S-16-001）。退会時は行を物理削除する。 */
@Entity
@Table(name = "member")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class MemberEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long memberId;
    private String lastName;
    private String firstName;
    private String lastNameKana;
    private String firstNameKana;
    private LocalDate birthDate;
    private String gender;
    @JdbcTypeCode(SqlTypes.CHAR)
    private String postalCode;
    private String address;
    private String phone;
    private String email;
    private String passwordHash;
    @Builder.Default
    private String status = MemberStatus.ACTIVE.code();
    @Builder.Default
    private Short failedLoginCount = 0;
    private Instant lockedUntil;
    @Embedded
    private Audit audit;
}

package com.example.infrastructure.member;

import com.example.domain.member.MemberStore;
import com.example.domain.member.MemberProfileStore;
import com.example.domain.member.MemberProfileStore.MemberProfileUpdate;
import com.example.domain.member.NewMember;
import com.example.domain.member.StoredMember;
import com.example.domain.code.Gender;
import com.example.domain.code.MemberStatus;
import java.sql.Date;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.jdbc.core.JdbcTemplate;

/** 会員のJDBC実装。同じメールアドレスの同時の登録は一意制約で直列になり、後の1件は作られない。 */
public final class JdbcMemberStore implements MemberStore, MemberProfileStore {

    private final JdbcTemplate jdbc;

    public JdbcMemberStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public OptionalLong createIfEmailAbsent(NewMember m, String passwordHash, String actor) {
        lockEmail(m.email());
        List<Long> ids = jdbc.query(
            "INSERT INTO member (last_name, first_name, last_name_kana, first_name_kana, birth_date, gender, "
                + "postal_code, address, phone, email, password_hash, status, created_by, updated_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) "
                + "ON CONFLICT ON CONSTRAINT uq_member_email DO NOTHING RETURNING member_id",
            (rs, row) -> rs.getLong("member_id"),
            m.lastName(), m.firstName(), m.lastNameKana(), m.firstNameKana(), Date.valueOf(m.birthDate()),
            m.gender().name(), m.postalCode(), m.address(), m.phone(), m.email(), passwordHash,
            MemberStatus.ACTIVE.code(), actor, actor);
        return ids.isEmpty() ? OptionalLong.empty() : OptionalLong.of(ids.get(0));
    }

    @Override
    public OptionalLong findMemberIdByEmail(String email) {
        List<Long> ids = jdbc.query("SELECT member_id FROM member WHERE email = ?",
            (rs, row) -> rs.getLong("member_id"), email);
        return ids.isEmpty() ? OptionalLong.empty() : OptionalLong.of(ids.get(0));
    }

    @Override
    public Optional<StoredMember> findById(long memberId) {
        return jdbc.query(
            "SELECT member_id, last_name, first_name, last_name_kana, first_name_kana, birth_date, gender, "
                + "postal_code, address, phone, email, password_hash FROM member WHERE member_id = ?",
            (rs, row) -> new StoredMember(rs.getLong("member_id"),
                new NewMember(rs.getString("last_name"), rs.getString("first_name"), rs.getString("last_name_kana"),
                    rs.getString("first_name_kana"), rs.getDate("birth_date").toLocalDate(),
                    Gender.valueOf(rs.getString("gender")), rs.getString("postal_code").trim(),
                    rs.getString("address"), rs.getString("phone"), rs.getString("email")),
                rs.getString("password_hash")), memberId).stream().findFirst();
    }

    @Override
    public boolean lockForUpdate(long memberId) {
        return !jdbc.query("SELECT member_id FROM member WHERE member_id = ? FOR UPDATE",
            (rs, row) -> rs.getLong("member_id"), memberId).isEmpty();
    }

    @Override
    public MemberProfileUpdate update(long memberId, NewMember profile, Optional<String> expectedPasswordHash,
                                      Optional<String> newPasswordHash, String actor) {
        if (expectedPasswordHash.isPresent() != newPasswordHash.isPresent()) {
            throw new IllegalArgumentException("パスワード変更の値が揃っていません");
        }

        lockEmail(profile.email());
        List<Long> conflicts = jdbc.query(
            "SELECT member_id FROM member WHERE email = ? AND member_id <> ? FOR UPDATE",
            (rs, row) -> rs.getLong("member_id"), profile.email(), memberId);
        if (!conflicts.isEmpty()) {
            return MemberProfileUpdate.EMAIL_ALREADY_REGISTERED;
        }

        int updated;
        if (newPasswordHash.isPresent()) {
            updated = jdbc.update(
                "UPDATE member SET last_name = ?, first_name = ?, last_name_kana = ?, first_name_kana = ?, "
                    + "birth_date = ?, gender = ?, postal_code = ?, address = ?, phone = ?, email = ?, "
                    + "password_hash = ?, updated_at = clock_timestamp(), updated_by = ? "
                    + "WHERE member_id = ? AND password_hash = ?",
                profile.lastName(), profile.firstName(), profile.lastNameKana(), profile.firstNameKana(),
                Date.valueOf(profile.birthDate()), profile.gender().name(), profile.postalCode(), profile.address(),
                profile.phone(), profile.email(), newPasswordHash.get(), actor, memberId, expectedPasswordHash.get());
        } else {
            updated = jdbc.update(
                "UPDATE member SET last_name = ?, first_name = ?, last_name_kana = ?, first_name_kana = ?, "
                    + "birth_date = ?, gender = ?, postal_code = ?, address = ?, phone = ?, email = ?, "
                    + "updated_at = clock_timestamp(), updated_by = ? WHERE member_id = ?",
                profile.lastName(), profile.firstName(), profile.lastNameKana(), profile.firstNameKana(),
                Date.valueOf(profile.birthDate()), profile.gender().name(), profile.postalCode(), profile.address(),
                profile.phone(), profile.email(), actor, memberId);
        }
        if (updated == 1) {
            return MemberProfileUpdate.UPDATED;
        }
        if (expectedPasswordHash.isPresent()
            && Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS "
                + "(SELECT 1 FROM member WHERE member_id = ?)", Boolean.class, memberId))) {
            return MemberProfileUpdate.PASSWORD_CHANGED;
        }
        return MemberProfileUpdate.MEMBER_NOT_FOUND;
    }

    private void lockEmail(String email) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))", rs -> null, email);
    }
}

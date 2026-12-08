package com.example.infrastructure.member;

import com.example.domain.member.MemberStore;
import com.example.domain.member.NewMember;
import java.sql.Date;
import java.util.List;
import java.util.OptionalLong;
import org.springframework.jdbc.core.JdbcTemplate;

/** 会員のJDBC実装。同じメールアドレスの同時の登録は一意制約で直列になり、後の1件は作られない。 */
public final class JdbcMemberStore implements MemberStore {

    private final JdbcTemplate jdbc;

    public JdbcMemberStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public OptionalLong createIfEmailAbsent(NewMember m, String passwordHash, String actor) {
        List<Long> ids = jdbc.query(
            "INSERT INTO member (last_name, first_name, last_name_kana, first_name_kana, birth_date, gender, "
                + "postal_code, address, phone, email, password_hash, status, created_by, updated_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?) "
                + "ON CONFLICT ON CONSTRAINT uq_member_email DO NOTHING RETURNING member_id",
            (rs, row) -> rs.getLong("member_id"),
            m.lastName(), m.firstName(), m.lastNameKana(), m.firstNameKana(), Date.valueOf(m.birthDate()),
            m.gender().name(), m.postalCode(), m.address(), m.phone(), m.email(), passwordHash, actor, actor);
        return ids.isEmpty() ? OptionalLong.empty() : OptionalLong.of(ids.get(0));
    }
}

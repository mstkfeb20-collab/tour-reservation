package com.example.infrastructure.web.member;

import com.example.application.member.PendingRegistration;
import com.example.domain.code.Gender;
import com.example.domain.member.NewMember;
import com.example.domain.session.SessionIds;
import java.sql.Date;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 確認待ちを共有DBに保存し、確認画面の受付トークンに結び付ける。 */
@Component
public class PendingRegistrations {

    private final JdbcTemplate jdbc;

    public PendingRegistrations(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void put(String sessionId, String token, PendingRegistration pending) {
        jdbc.update("DELETE FROM registration_draft WHERE expires_at <= clock_timestamp()");
        NewMember m = pending.member();
        jdbc.update("""
            INSERT INTO registration_draft
                (session_hash, token_hash, last_name, first_name, last_name_kana, first_name_kana, birth_date,
                 gender, postal_code, address, phone, email, password_hash, expires_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp() + interval '30 minutes',
                    'visitor', 'visitor')
            ON CONFLICT (session_hash) DO UPDATE SET
                token_hash = EXCLUDED.token_hash, last_name = EXCLUDED.last_name, first_name = EXCLUDED.first_name,
                last_name_kana = EXCLUDED.last_name_kana, first_name_kana = EXCLUDED.first_name_kana,
                birth_date = EXCLUDED.birth_date, gender = EXCLUDED.gender, postal_code = EXCLUDED.postal_code,
                address = EXCLUDED.address, phone = EXCLUDED.phone, email = EXCLUDED.email,
                password_hash = EXCLUDED.password_hash, expires_at = EXCLUDED.expires_at,
                updated_at = clock_timestamp(), updated_by = 'visitor'
            """, SessionIds.hash(sessionId), SessionIds.hash(token), m.lastName(), m.firstName(), m.lastNameKana(),
            m.firstNameKana(), Date.valueOf(m.birthDate()), m.gender().name(), m.postalCode(), m.address(),
            m.phone(), m.email(), pending.passwordHash());
    }

    public Optional<PendingRegistration> get(String sessionId, String token) {
        if (token == null || token.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.query("""
            SELECT * FROM registration_draft
            WHERE session_hash = ? AND token_hash = ? AND expires_at > clock_timestamp()
            """, (rs, row) -> new PendingRegistration(new NewMember(
                rs.getString("last_name"), rs.getString("first_name"), rs.getString("last_name_kana"),
                rs.getString("first_name_kana"), rs.getDate("birth_date").toLocalDate(),
                Gender.valueOf(rs.getString("gender")), rs.getString("postal_code").trim(),
                rs.getString("address"), rs.getString("phone"), rs.getString("email")),
                rs.getString("password_hash")), SessionIds.hash(sessionId), SessionIds.hash(token))
            .stream().findFirst();
    }

    public boolean consume(String sessionId, String token) {
        return jdbc.update("""
            DELETE FROM registration_draft
            WHERE session_hash = ? AND token_hash = ? AND expires_at > clock_timestamp()
            """, SessionIds.hash(sessionId), SessionIds.hash(token)) == 1;
    }
}

package com.example.infrastructure.web.member;

import com.example.application.member.PendingMemberChange;
import com.example.domain.code.Gender;
import com.example.domain.member.MemberProfileDraftStore;
import com.example.domain.member.NewMember;
import com.example.domain.session.SessionIds;
import java.sql.Date;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 会員情報変更の確認待ちを共有DBに保存し、受付トークンに結び付ける。 */
@Component
public class PendingMemberChanges implements MemberProfileDraftStore {

    private final JdbcTemplate jdbc;

    public PendingMemberChanges(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void put(String sessionId, long memberId, String token, PendingMemberChange pending) {
        jdbc.update("DELETE FROM profile_change_draft WHERE expires_at <= clock_timestamp()");
        NewMember profile = pending.profile();
        jdbc.update("""
            INSERT INTO profile_change_draft
                (session_hash, member_id, token_hash, last_name, first_name, last_name_kana, first_name_kana,
                 birth_date, gender, postal_code, address, phone, email, expected_password_hash, new_password_hash,
                 expires_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, clock_timestamp() + interval '30 minutes', ?, ?)
            ON CONFLICT (session_hash) DO UPDATE SET
                member_id = EXCLUDED.member_id, token_hash = EXCLUDED.token_hash,
                last_name = EXCLUDED.last_name, first_name = EXCLUDED.first_name,
                last_name_kana = EXCLUDED.last_name_kana, first_name_kana = EXCLUDED.first_name_kana,
                birth_date = EXCLUDED.birth_date, gender = EXCLUDED.gender, postal_code = EXCLUDED.postal_code,
                address = EXCLUDED.address, phone = EXCLUDED.phone, email = EXCLUDED.email,
                expected_password_hash = EXCLUDED.expected_password_hash,
                new_password_hash = EXCLUDED.new_password_hash, expires_at = EXCLUDED.expires_at,
                updated_at = clock_timestamp(), updated_by = EXCLUDED.updated_by
            """, SessionIds.hash(sessionId), memberId, SessionIds.hash(token), profile.lastName(),
            profile.firstName(), profile.lastNameKana(), profile.firstNameKana(), Date.valueOf(profile.birthDate()),
            profile.gender().name(), profile.postalCode(), profile.address(), profile.phone(), profile.email(),
            pending.expectedPasswordHash().orElse(null), pending.newPasswordHash().orElse(null),
            Long.toString(memberId), Long.toString(memberId));
    }

    public Optional<PendingMemberChange> get(String sessionId, long memberId, String token) {
        if (token == null || token.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.query("""
            SELECT * FROM profile_change_draft
            WHERE session_hash = ? AND member_id = ? AND token_hash = ? AND expires_at > clock_timestamp()
            """, (rs, row) -> new PendingMemberChange(new NewMember(
                rs.getString("last_name"), rs.getString("first_name"), rs.getString("last_name_kana"),
                rs.getString("first_name_kana"), rs.getDate("birth_date").toLocalDate(),
                Gender.valueOf(rs.getString("gender")), rs.getString("postal_code").trim(),
                rs.getString("address"), rs.getString("phone"), rs.getString("email")),
                Optional.ofNullable(rs.getString("expected_password_hash")),
                Optional.ofNullable(rs.getString("new_password_hash"))),
            SessionIds.hash(sessionId), memberId, SessionIds.hash(token)).stream().findFirst();
    }

    @Override
    public boolean consume(String sessionId, long memberId, String token) {
        return token != null && !token.isEmpty() && jdbc.update("""
            DELETE FROM profile_change_draft
            WHERE session_hash = ? AND member_id = ? AND token_hash = ? AND expires_at > clock_timestamp()
            """, SessionIds.hash(sessionId), memberId, SessionIds.hash(token)) == 1;
    }
}

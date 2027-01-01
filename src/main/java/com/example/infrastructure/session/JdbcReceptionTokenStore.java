package com.example.infrastructure.session;

import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.code.SessionStatus;
import com.example.domain.session.SessionPolicy;
import com.example.domain.reservation.ReservationQuote;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcReceptionTokenStore implements ReceptionTokenStore {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public JdbcReceptionTokenStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void issue(String tokenHash, String sessionHash, String action) {
        jdbc.update("DELETE FROM reception_token WHERE expires_at <= clock_timestamp()");
        int created = jdbc.update("""
            INSERT INTO reception_token (
                token_hash, session_hash, action, expires_at, created_by, updated_by)
            SELECT ?, ?, ?, clock_timestamp() + (? * INTERVAL '1 second'), 'visitor', 'visitor'
            FROM app_session WHERE session_hash = ? AND status = ?
            """, tokenHash, sessionHash, action, SessionPolicy.ABSOLUTE_TIMEOUT.toSeconds(), sessionHash,
            SessionStatus.ACTIVE.code());
        if (created != 1) {
            throw new IllegalStateException("有効なセッションに受付トークンを発行できません");
        }
    }

    @Override
    public boolean consume(String tokenHash, String sessionHash, String action) {
        return jdbc.update("""
            DELETE FROM reception_token
            WHERE token_hash = ? AND session_hash = ? AND action = ? AND expires_at > clock_timestamp()
            """, tokenHash, sessionHash, action) == 1;
    }

    @Override
    public void issueQuote(String tokenHash, String sessionHash, String action, ReservationQuote quote) {
        issue(tokenHash, sessionHash, action);
        try {
            jdbc.update("UPDATE reception_token SET reservation_quote = CAST(? AS jsonb) WHERE token_hash = ?",
                objectMapper.writeValueAsString(quote), tokenHash);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("確認した旅行代金を保存できません", e);
        }
    }

    @Override
    public Optional<ReservationQuote> findQuote(String tokenHash, String sessionHash, String action) {
        return jdbc.query("""
            SELECT reservation_quote::text FROM reception_token
             WHERE token_hash = ? AND session_hash = ? AND action = ?
               AND expires_at > clock_timestamp() AND reservation_quote IS NOT NULL
            """, (rs, row) -> {
                try {
                    return objectMapper.readValue(rs.getString(1), ReservationQuote.class);
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException("確認した旅行代金を読み込めません", e);
                }
            }, tokenHash, sessionHash, action).stream().findFirst();
    }
}

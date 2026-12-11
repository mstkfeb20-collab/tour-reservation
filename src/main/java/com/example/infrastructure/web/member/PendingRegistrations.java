package com.example.infrastructure.web.member;

import com.example.application.member.PendingRegistration;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 確認画面を待つ登録を、セッションIDごとにサーバー側へ置く。パスワードはハッシュだけで、画面には載せない。
 * 置き場所はこのアプリのメモリなので、2台構成では同じ台に続く必要がある。
 */
@Component
public class PendingRegistrations {

    static final Duration TTL = Duration.ofMinutes(30);

    private record Entry(PendingRegistration pending, Instant expiresAt) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public PendingRegistrations(Clock clock) {
        this.clock = clock;
    }

    public void put(String sessionId, PendingRegistration pending) {
        Instant now = clock.instant();
        entries.values().removeIf(e -> e.expiresAt().isBefore(now));
        entries.put(sessionId, new Entry(pending, now.plus(TTL)));
    }

    public Optional<PendingRegistration> take(String sessionId) {
        Entry entry = entries.remove(sessionId);
        if (entry == null || entry.expiresAt().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(entry.pending());
    }

    public Optional<PendingRegistration> get(String sessionId) {
        Entry entry = entries.get(sessionId);
        if (entry == null || entry.expiresAt().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(entry.pending());
    }

    public void remove(String sessionId, PendingRegistration pending) {
        entries.computeIfPresent(sessionId, (key, entry) -> entry.pending() == pending ? null : entry);
    }
}

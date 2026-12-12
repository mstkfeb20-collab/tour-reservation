package com.example.infrastructure.web.member;

import com.example.application.member.PendingMemberChange;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** Holds validated profile changes by authenticated session until the update is confirmed. */
@Component
public class PendingMemberChanges {

    private static final Duration TTL = Duration.ofMinutes(30);

    private record Entry(PendingMemberChange pending, Instant expiresAt) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final Clock clock;

    public PendingMemberChanges(Clock clock) {
        this.clock = clock;
    }

    public void put(String sessionId, PendingMemberChange pending) {
        Instant now = clock.instant();
        entries.values().removeIf(entry -> entry.expiresAt().isBefore(now));
        entries.put(sessionId, new Entry(pending, now.plus(TTL)));
    }

    public Optional<PendingMemberChange> get(String sessionId) {
        Entry entry = entries.get(sessionId);
        if (entry == null || entry.expiresAt().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(entry.pending());
    }

    public void remove(String sessionId, PendingMemberChange pending) {
        entries.computeIfPresent(sessionId, (key, entry) -> entry.pending() == pending ? null : entry);
    }
}

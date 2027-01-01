package com.example.application.session;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.security.ReceptionTokenStore;
import com.example.domain.session.SessionIds;
import com.example.domain.reservation.ReservationQuote;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.Function;

/** Issues session- and action-bound, single-use request tokens. */
public final class ReceptionTokens {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;
    private static final int TOKEN_LENGTH = 43;
    private static final int MAX_ACTION_LENGTH = 100;

    private final ReceptionTokenStore store;
    private final TransactionBoundary tx;

    public ReceptionTokens(ReceptionTokenStore store, TransactionBoundary tx) {
        this.store = store;
        this.tx = tx;
    }

    public String issue(String sessionId, String action) {
        return issue(sessionId, action, null);
    }

    public String issue(String sessionId, String action, ReservationQuote quote) {
        requireAction(action);
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String tokenHash = hash(token);
        String sessionHash = SessionIds.hash(sessionId);
        tx.required(() -> {
            if (quote == null) {
                store.issue(tokenHash, sessionHash, action);
            } else {
                store.issueQuote(tokenHash, sessionHash, action, quote);
            }
            return null;
        });
        return token;
    }

    public Optional<ReservationQuote> quote(String sessionId, String action, String token) {
        if (token == null || token.length() != TOKEN_LENGTH || !validAction(action)) {
            return Optional.empty();
        }
        return store.findQuote(hash(token), SessionIds.hash(sessionId), action);
    }

    public <T> Optional<T> executeQuoted(String sessionId, String action, String token,
                                         Function<ReservationQuote, T> work) {
        return execute(sessionId, action, token, () -> {
            ReservationQuote quote = quote(sessionId, action, token).orElseThrow(TokenAlreadyUsed::new);
            return work.apply(quote);
        });
    }

    public boolean consume(String sessionId, String action, String token) {
        if (token == null || token.length() != TOKEN_LENGTH || !validAction(action)) {
            return false;
        }
        String sessionHash = SessionIds.hash(sessionId);
        String tokenHash = hash(token);
        return tx.required(() -> store.consume(tokenHash, sessionHash, action));
    }

    /** 業務更新の最後にトークンを消費し、使えなければ更新をロールバックする。 */
    public <T> Optional<T> execute(String sessionId, String action, String token, Supplier<T> work) {
        tx.requireNoTransaction();
        try {
            return Optional.of(tx.required(() -> {
                T result = work.get();
                if (!consume(sessionId, action, token)) {
                    throw new TokenAlreadyUsed();
                }
                return result;
            }));
        } catch (TokenAlreadyUsed e) {
            return Optional.empty();
        }
    }

    private static final class TokenAlreadyUsed extends RuntimeException {
    }

    private static void requireAction(String action) {
        if (!validAction(action)) {
            throw new IllegalArgumentException("受付操作が正しくありません");
        }
    }

    private static boolean validAction(String action) {
        return action != null && !action.isBlank() && action.length() <= MAX_ACTION_LENGTH;
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 が使えません", e);
        }
    }
}

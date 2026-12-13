package com.example.domain.security;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * CSRFトークン（S-14-001/D-11006/1）。セッションIDにひもづけて HMAC-SHA256 で作るので、保存場所を要らず、
 * 別のセッションのトークンは通らない。状態変更を伴う要求（GET・HEAD・OPTIONS 以外）で必ず検証する。
 */
public final class CsrfTokens {

    private static final int MIN_SECRET_BYTES = 32;
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final byte[] secret;

    public CsrfTokens(byte[] secret) {
        if (secret == null || secret.length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("CSRFの秘密値は32バイト以上が必要です");
        }
        this.secret = secret.clone();
    }

    public String issue(String sessionId) {
        if (sessionId == null || sessionId.isEmpty()) {
            throw new IllegalArgumentException("セッションIDがありません");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(sessionId.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 が使えません", e);
        }
    }

    public boolean isValid(String sessionId, String token) {
        if (sessionId == null || sessionId.isEmpty() || token == null) {
            return false;
        }
        return MessageDigest.isEqual(issue(sessionId).getBytes(StandardCharsets.UTF_8),
            token.getBytes(StandardCharsets.UTF_8));
    }

    public String sign(String sessionId, String purpose, String content) {
        return signature(sessionId, purpose, content);
    }

    public boolean isValidSignature(String sessionId, String purpose, String content, String signature) {
        if (signature == null) {
            return false;
        }
        return MessageDigest.isEqual(
            signature(sessionId, purpose, content).getBytes(StandardCharsets.US_ASCII),
            signature.getBytes(StandardCharsets.US_ASCII));
    }

    private String signature(String sessionId, String purpose, String content) {
        if (sessionId == null || sessionId.isEmpty() || purpose == null || purpose.isBlank() || content == null) {
            throw new IllegalArgumentException("署名対象が正しくありません");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update("signed-request:v1\0".getBytes(StandardCharsets.US_ASCII));
            mac.update(sessionId.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            mac.update(purpose.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 が使えません", e);
        }
    }

    /** トークンの検証が必要な要求か。GET などの参照では更新しない前提（更新するGETは作らない）。 */
    public static boolean requiresToken(String httpMethod) {
        return httpMethod == null || !SAFE_METHODS.contains(httpMethod.toUpperCase(java.util.Locale.ROOT));
    }
}

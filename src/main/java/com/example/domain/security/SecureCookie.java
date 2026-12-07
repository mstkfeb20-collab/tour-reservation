package com.example.domain.security;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Set-Cookie の値に Secure・HttpOnly・SameSite=Lax を必ず付ける（S-14-001）。既にある同名の属性は取り除き、
 * SameSite=None などの弱い値は Lax に置き換える。Strict でなく Lax なのは、決済画面から戻ったときもセッションを保つため。
 */
public final class SecureCookie {

    private static final Pattern HARDENED = Pattern.compile("secure|httponly|samesite", Pattern.CASE_INSENSITIVE);

    private SecureCookie() {
    }

    public static String harden(String setCookie) {
        if (setCookie == null || setCookie.isBlank()) {
            throw new IllegalArgumentException("Set-Cookie の値が必要です");
        }
        List<String> parts = new ArrayList<>();
        for (String part : setCookie.split(";")) {
            String attribute = part.trim();
            String name = attribute.contains("=") ? attribute.substring(0, attribute.indexOf('=')).trim() : attribute;
            boolean first = parts.isEmpty();
            if (first || !HARDENED.matcher(name).matches()) {
                parts.add(attribute);
            }
        }
        parts.add("Secure");
        parts.add("HttpOnly");
        parts.add("SameSite=Lax");
        return String.join("; ", parts);
    }
}

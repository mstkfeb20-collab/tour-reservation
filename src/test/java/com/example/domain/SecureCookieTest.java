package com.example.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.security.SecureCookie;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class SecureCookieTest {

    @Test
    @Tag("S-14-001/D-11007/2")
    void 属性のない値にSecureとHttpOnlyとSameSiteを付ける() {
        assertThat(SecureCookie.harden("a=b")).isEqualTo("a=b; Secure; HttpOnly; SameSite=Lax");
        assertThat(SecureCookie.harden("a=b; Path=/; Max-Age=60"))
            .isEqualTo("a=b; Path=/; Max-Age=60; Secure; HttpOnly; SameSite=Lax");
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void 弱い属性や重複は取り除いてLaxにそろえる() {
        assertThat(SecureCookie.harden("a=b; samesite=None; secure; HTTPONLY; Path=/"))
            .isEqualTo("a=b; Path=/; Secure; HttpOnly; SameSite=Lax");
        assertThat(SecureCookie.harden("a=b; SameSite=Strict")).endsWith("; SameSite=Lax").doesNotContain("Strict");
    }

    @Test
    void 値のない名前でも属性の名前は取り違えない() {
        assertThat(SecureCookie.harden("secure=1; Domain=x")).startsWith("secure=1; Domain=x");
    }

    @Test
    void 空は拒否する() {
        assertThatThrownBy(() -> SecureCookie.harden(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SecureCookie.harden(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}

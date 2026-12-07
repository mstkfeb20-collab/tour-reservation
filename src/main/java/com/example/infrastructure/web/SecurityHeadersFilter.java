package com.example.infrastructure.web;

import com.example.domain.security.SecureCookie;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 全画面の応答に効く共通の防御。アプリが付ける Cookie は Secure・HttpOnly・SameSite=Lax に直し、
 * HTTPS の要求（手前の TLS 終端からの転送ヘッダーを信用した後）には HSTS を付ける。
 * セッション Cookie は server.servlet.session.cookie.* で同じ属性にしている。
 */
public final class SecurityHeadersFilter extends OncePerRequestFilter {

    static final String HSTS = "max-age=31536000; includeSubDomains";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        if (request.isSecure()) {
            response.setHeader("Strict-Transport-Security", HSTS);
        }
        chain.doFilter(request, new HardenedCookies(response));
    }

    private static final class HardenedCookies extends HttpServletResponseWrapper {

        private static final Pattern SET_COOKIE = Pattern.compile("set-cookie", Pattern.CASE_INSENSITIVE);

        HardenedCookies(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void addCookie(Cookie cookie) {
            cookie.setSecure(true);
            cookie.setHttpOnly(true);
            cookie.setAttribute("SameSite", "Lax");
            super.addCookie(cookie);
        }

        @Override
        public void addHeader(String name, String value) {
            super.addHeader(name, isSetCookie(name) ? SecureCookie.harden(value) : value);
        }

        @Override
        public void setHeader(String name, String value) {
            super.setHeader(name, isSetCookie(name) ? SecureCookie.harden(value) : value);
        }

        private static boolean isSetCookie(String name) {
            return SET_COOKIE.matcher(name).matches();
        }
    }
}

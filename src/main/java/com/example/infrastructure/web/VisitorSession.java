package com.example.infrastructure.web;

import com.example.application.session.SessionCheck;
import com.example.application.session.SharedSessions;
import com.example.domain.security.CsrfTokens;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 画面の要求ごとにセッションを確かめる共通部品（共有DBセッション：S-16-019）。有効なセッションがなければ、
 * ログイン前のセッションを作って Cookie で返す。CSRFトークンはセッションIDにひもづく（S-14-001/D-11006/1）。
 * 状態を変える要求（POST）は、画面が出したトークンを {@link #requireCsrf} で必ず確かめる。
 */
@Component
public class VisitorSession {

    public static final String COOKIE_NAME = "TOUR_SESSION";
    public static final String CSRF_PARAMETER = "_csrf";
    public static final String RECEIPT_PARAMETER = "_receiptToken";
    private static final String ACTOR = "visitor";

    private final SharedSessions sessions;
    private final CsrfTokens csrf;

    public VisitorSession(SharedSessions sessions, CsrfTokens csrf) {
        this.sessions = sessions;
        this.csrf = csrf;
    }

    /** 要求に結びついたセッション。memberId はログイン前なら null。 */
    public record Current(String sessionId, Long memberId) {

        public boolean isLoggedIn() {
            return memberId != null;
        }
    }

    public Current resolve(HttpServletRequest request, HttpServletResponse response) {
        String sessionId = cookieValue(request);
        if (sessionId != null && sessions.check(sessionId, ACTOR) instanceof SessionCheck.Active active) {
            return new Current(sessionId, active.memberId());
        }
        String started = sessions.start(null, ACTOR);
        setSessionCookie(response, started);
        return new Current(started, null);
    }

    public void setSessionCookie(HttpServletResponse response, String sessionId) {
        Cookie cookie = new Cookie(COOKIE_NAME, sessionId);
        cookie.setPath("/");
        cookie.setSecure(true);
        cookie.setHttpOnly(true);
        cookie.setAttribute("SameSite", "Lax");
        response.addCookie(cookie);
    }

    public void clearSessionCookie(HttpServletResponse response) {
        Cookie cookie = new Cookie(COOKIE_NAME, "");
        cookie.setPath("/");
        cookie.setSecure(true);
        cookie.setHttpOnly(true);
        cookie.setAttribute("SameSite", "Lax");
        cookie.setMaxAge(0);
        response.addCookie(cookie);
    }

    public String csrfToken(Current current) {
        return csrf.issue(current.sessionId());
    }

    public void requireCsrf(Current current, String token) {
        if (!hasValidCsrf(current, token)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    public boolean hasValidCsrf(Current current, String token) {
        return csrf.isValid(current.sessionId(), token);
    }

    private static String cookieValue(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName()) && !cookie.getValue().isEmpty()) {
                return cookie.getValue();
            }
        }
        return null;
    }
}

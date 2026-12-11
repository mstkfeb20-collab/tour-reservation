package com.example.infrastructure.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class MemberSessionInterceptor implements HandlerInterceptor {

    private final VisitorSession visitors;

    public MemberSessionInterceptor(VisitorSession visitors) {
        this.visitors = visitors;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws IOException {
        if (!(handler instanceof HandlerMethod method) || !requiresMember(method)) {
            return true;
        }
        VisitorSession.Current current = visitors.resolve(request, response);
        if (current.isLoggedIn()) {
            return true;
        }
        response.setHeader("Cache-Control", "no-store");
        String returnTo = returnDestination(request);
        response.sendRedirect(request.getContextPath() + "/login?returnTo="
            + URLEncoder.encode(returnTo, StandardCharsets.UTF_8));
        return false;
    }

    private static boolean requiresMember(HandlerMethod method) {
        return method.hasMethodAnnotation(MemberRequired.class)
            || method.getBeanType().isAnnotationPresent(MemberRequired.class);
    }

    private static String returnDestination(HttpServletRequest request) {
        if (!"GET".equals(request.getMethod())) {
            String referer = request.getHeader("Referer");
            if (referer != null) {
                try {
                    URI source = URI.create(referer);
                    URI target = URI.create(request.getRequestURL().toString());
                    if (source.isAbsolute() && sameOrigin(source, target) && safePath(source.getRawPath())) {
                        return source.getRawPath() + (source.getRawQuery() == null ? "" : "?" + source.getRawQuery());
                    }
                } catch (IllegalArgumentException ignored) {
                    return request.getRequestURI();
                }
            }
        }
        return request.getRequestURI() + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
    }

    private static boolean sameOrigin(URI left, URI right) {
        return asciiEqualsIgnoreCase(left.getScheme(), right.getScheme())
            && asciiEqualsIgnoreCase(left.getHost(), right.getHost())
            && effectivePort(left) == effectivePort(right);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return asciiEqualsIgnoreCase("https", uri.getScheme()) ? 443 : 80;
    }

    private static boolean asciiEqualsIgnoreCase(String left, String right) {
        if (left == null || right == null || left.length() != right.length()) {
            return false;
        }
        for (int i = 0; i < left.length(); i++) {
            char a = left.charAt(i);
            char b = right.charAt(i);
            if (a > 127 || b > 127) {
                return false;
            }
            if (a >= 'A' && a <= 'Z') {
                a += 'a' - 'A';
            }
            if (b >= 'A' && b <= 'Z') {
                b += 'a' - 'A';
            }
            if (a != b) {
                return false;
            }
        }
        return true;
    }

    private static boolean safePath(String path) {
        return path != null && path.startsWith("/") && !path.startsWith("//") && !path.contains("\\");
    }
}

package com.example.infrastructure.web;

import jakarta.servlet.http.HttpServletResponse;

public final class CacheHeaders {

    private CacheHeaders() {
    }

    public static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}

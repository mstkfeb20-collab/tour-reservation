package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

class CacheHeadersTest {

    @Test
    void replacesExistingCacheControlWithoutChangingOtherHeaders() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.addHeader("Cache-Control", "public");
        response.addHeader("Cache-Control", "max-age=60");
        response.setHeader("Vary", "Accept");

        CacheHeaders.noStore(response);

        assertThat(response.getHeaders("Cache-Control")).containsExactly("no-store");
        assertThat(response.getHeader("Vary")).isEqualTo("Accept");
    }
}

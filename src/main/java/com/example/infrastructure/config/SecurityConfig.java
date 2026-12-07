package com.example.infrastructure.config;

import com.example.domain.security.CsrfTokens;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** セキュリティの共通部品。秘密値は環境別の秘密管理機構から環境変数で受け取り、ソースに書かない（S-14-001/D-11007/1）。 */
@Configuration
public class SecurityConfig {

    @Bean
    public CsrfTokens csrfTokens(@Value("${app.security.csrf-secret}") String secret) {
        return new CsrfTokens(secret.getBytes(StandardCharsets.UTF_8));
    }
}

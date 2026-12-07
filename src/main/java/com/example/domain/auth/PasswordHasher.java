package com.example.domain.auth;

/** パスワードの不可逆ハッシュ（S-14-001/D-11001/2：BCrypt）。実装は infrastructure。 */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hash);
}

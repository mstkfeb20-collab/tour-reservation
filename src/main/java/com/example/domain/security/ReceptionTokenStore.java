package com.example.domain.security;

/** DB-backed storage for single-use screen request tokens. */
public interface ReceptionTokenStore {

    void issue(String tokenHash, String sessionHash, String action);

    boolean consume(String tokenHash, String sessionHash, String action);
}

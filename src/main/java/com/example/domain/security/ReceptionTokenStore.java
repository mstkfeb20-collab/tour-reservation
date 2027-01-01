package com.example.domain.security;

import com.example.domain.reservation.ReservationQuote;
import java.util.Optional;

/** DB-backed storage for single-use screen request tokens. */
public interface ReceptionTokenStore {

    void issue(String tokenHash, String sessionHash, String action);

    void issueQuote(String tokenHash, String sessionHash, String action, ReservationQuote quote);

    Optional<ReservationQuote> findQuote(String tokenHash, String sessionHash, String action);

    boolean consume(String tokenHash, String sessionHash, String action);
}

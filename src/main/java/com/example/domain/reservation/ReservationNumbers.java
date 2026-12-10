package com.example.domain.reservation;

import java.security.SecureRandom;

/** 予約番号の候補を生成する（S-17-001/D-04012）。一意性は登録時にDBで確かめる。 */
public final class ReservationNumbers {

    private static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private ReservationNumbers() {
    }

    public static String generate() {
        StringBuilder number = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            number.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return number.toString();
    }
}

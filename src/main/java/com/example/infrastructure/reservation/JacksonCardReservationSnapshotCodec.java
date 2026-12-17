package com.example.infrastructure.reservation;

import com.example.application.reservation.CardReservationSnapshot;
import com.example.application.reservation.CardReservationSnapshotCodec;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

public final class JacksonCardReservationSnapshotCodec implements CardReservationSnapshotCodec {

    private final ObjectMapper objectMapper;

    public JacksonCardReservationSnapshotCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String encode(CardReservationSnapshot snapshot) {
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("決済注文の予約入力を保存できません", e);
        }
    }

    @Override
    public CardReservationSnapshot decode(String value) {
        try {
            return objectMapper.readValue(value, CardReservationSnapshot.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("決済注文の予約入力を読み込めません", e);
        }
    }
}

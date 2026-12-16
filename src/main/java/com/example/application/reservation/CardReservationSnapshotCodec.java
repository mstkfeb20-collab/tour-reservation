package com.example.application.reservation;

public interface CardReservationSnapshotCodec {

    String encode(CardReservationSnapshot snapshot);

    CardReservationSnapshot decode(String value);
}

package com.example.infrastructure.web.tour;

public record DepartureRowView(
    long departureId,
    String departureDate,
    int adultPrice,
    int adultExclusivePrice,
    int childPrice,
    int childExclusivePrice,
    int remainingSeats,
    String displayStatus,
    boolean bookable,
    String csrfToken,
    String receiptToken) {
}

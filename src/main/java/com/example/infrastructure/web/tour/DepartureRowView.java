package com.example.infrastructure.web.tour;

public record DepartureRowView(
    long departureId,
    String departureDate,
    int adultPrice,
    int childPrice,
    int remainingSeats,
    String displayStatus,
    boolean bookable,
    String csrfToken,
    String receiptToken) {
}

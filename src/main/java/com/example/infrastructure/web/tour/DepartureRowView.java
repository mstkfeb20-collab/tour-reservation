package com.example.infrastructure.web.tour;

import java.time.LocalDate;

public record DepartureRowView(
    long departureId,
    LocalDate departureDate,
    int adultPrice,
    int childPrice,
    int remainingSeats,
    String displayStatus,
    boolean bookable) {
}

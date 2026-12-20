package com.example.domain.tour;

import com.example.domain.code.DepartureStatus;
import java.time.LocalDate;

public record DepartureInfo(
    long departureId,
    LocalDate departureDate,
    int adultPrice,
    int childPrice,
    int remainingSeats,
    DepartureStatus status) {

    public String displayStatus(LocalDate today, int bookingDaysBeforeDeparture) {
        return status.displayLabel(departureDate, today, bookingDaysBeforeDeparture);
    }

    public boolean acceptsReservations(LocalDate today, int bookingDaysBeforeDeparture, int adultCount,
                                       int childCount, int infantCount, int maxPartySize) {
        return adultCount >= 1 && adultCount + childCount >= 1 && adultCount + childCount <= maxPartySize
            && infantCount >= 0 && infantCount <= adultCount
            && remainingSeats >= adultCount + childCount
            && status.acceptsReservations(departureDate, today, bookingDaysBeforeDeparture);
    }
}

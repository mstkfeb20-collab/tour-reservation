package com.example.application.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParty;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("REQ-22006")
@DisplayName("予約確定内容の検証")
class ReservationBookingValidationTest {

    private static final ReservationParty PARTY = new ReservationParty(1, 0, 0);
    private static final ReservationContact CONTACT =
        ReservationContact.parse("09012345678", "booking@example.com").orElseThrow();
    private static final LocalDate DATE = LocalDate.of(2026, 12, 20);

    @Test
    @Tag("S-26-006/D-15001/1")
    @DisplayName("確定内容は人数に合う参加者を不変リストで保持する")
    void acceptsValidBookingAndCopiesParticipants() {
        List<ReservationBooking.Participant> participants = new ArrayList<>(List.of(participant()));
        ReservationBooking booking = new ReservationBooking(1, 2, PARTY, CONTACT, DATE, participants);
        participants.clear();

        assertThat(booking.participants()).containsExactly(participant());
        assertThatThrownBy(() -> booking.participants().add(participant()))
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @Tag("S-26-006/D-15001/1")
    @DisplayName("確定内容のIDと必須項目が欠けていれば拒否する")
    void rejectsMissingBookingValues() {
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(0, 2, PARTY, CONTACT, DATE, List.of(participant())));
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 0, PARTY, CONTACT, DATE, List.of(participant())));
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 2, null, CONTACT, DATE, List.of(participant())));
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 2, PARTY, null, DATE, List.of(participant())));
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 2, PARTY, CONTACT, null, List.of(participant())));
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 2, PARTY, CONTACT, DATE, null));
    }

    @Test
    @Tag("S-26-006/D-15001/1")
    @DisplayName("参加者数が予約人数と一致しない確定内容は拒否する")
    void rejectsParticipantCountMismatch() {
        assertThatIllegalArgumentException().isThrownBy(
            () -> new ReservationBooking(1, 2, PARTY, CONTACT, DATE, List.of()));
    }

    @Test
    @Tag("S-26-006/D-15003/5")
    @DisplayName("参加者の順序・区分・氏名・性別・生年月日が欠けていれば拒否する")
    void rejectsMissingParticipantValues() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            0, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, null, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, null, "太郎", "ヤマダ", "タロウ", Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", null, "ヤマダ", "タロウ", Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", null, "タロウ", Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", null, Gender.MALE, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", null, DATE));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE, null));
    }

    private static ReservationBooking.Participant participant() {
        return new ReservationBooking.Participant(
            1, ParticipantType.ADULT, "山田", "太郎", "ヤマダ", "タロウ", Gender.MALE,
            LocalDate.of(1990, 1, 1));
    }
}

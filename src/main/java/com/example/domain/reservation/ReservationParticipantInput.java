package com.example.domain.reservation;

import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.input.InputNormalizer;
import com.example.domain.input.TextInput;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/** SC-07の参加者入力。 */
public record ReservationParticipantInput(String lastName, String firstName, String lastNameKana,
                                          String firstNameKana, Gender gender, LocalDate birthDate) {

    public ReservationParticipantInput {
        if (lastName == null || firstName == null || lastNameKana == null || firstNameKana == null
            || gender == null || birthDate == null) {
            throw new IllegalArgumentException("参加者情報が不足しています");
        }
    }

    public static Optional<ReservationParticipantInput> parse(String lastName, String firstName,
                                                               String lastNameKana, String firstNameKana,
                                                               String gender, String birthDate) {
        var familyName = name(lastName);
        var givenName = name(firstName);
        var familyKana = name(lastNameKana);
        var givenKana = name(firstNameKana);
        var parsedGender = gender(gender);
        var parsedBirthDate = birthDate(birthDate);
        if (familyName.isEmpty() || givenName.isEmpty() || familyKana.isEmpty() || givenKana.isEmpty()
            || parsedGender.isEmpty() || parsedBirthDate.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new ReservationParticipantInput(familyName.get(), givenName.get(), familyKana.get(),
            givenKana.get(), parsedGender.get(), parsedBirthDate.get()));
    }

    public ParticipantType typeAt(LocalDate departureDate) {
        return ParticipantType.atDeparture(birthDate, departureDate);
    }

    private static Optional<String> name(String value) {
        return InputNormalizer.strippedText(value)
            .map(text -> Normalizer.normalize(text, Normalizer.Form.NFKC).strip())
            .filter(text -> !text.isEmpty() && text.codePointCount(0, text.length()) <= 50);
    }

    private static Optional<Gender> gender(String value) {
        if (value == null) {
            return Optional.empty();
        }
        for (Gender option : Gender.values()) {
            if (option.name().equals(value)) {
                return Optional.of(option);
            }
        }
        return Optional.empty();
    }

    private static Optional<LocalDate> birthDate(String value) {
        if (!TextInput.isValid(value)) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(value.strip()));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}

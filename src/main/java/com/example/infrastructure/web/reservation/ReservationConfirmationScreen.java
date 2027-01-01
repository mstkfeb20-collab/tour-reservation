package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.reservation.ReservationBooking;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.Gender;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.security.CsrfTokens;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParticipantInput;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.CancellationRates;
import com.example.domain.reservation.ReservationParameters;
import com.example.domain.reservation.ReservationPrice;
import com.example.domain.reservation.ReservationQuote;
import com.example.domain.reservation.TaxRates;
import com.example.application.session.ReceptionTokens;
import com.example.infrastructure.web.VisitorSession;
import com.example.infrastructure.web.reservation.ReservationInputScreen.ParticipantSlot;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;

@Component
final class ReservationConfirmationScreen {

    private static final String CONFIRMATION_SIGNATURE_PURPOSE = "RESERVATION_CONFIRM";

    private final ResumeReservationEntry resumeReservationEntry;
    private final CsrfTokens confirmationSignatures;
    private final ReservationScreenCommon screenCommon;
    private final ReservationInputScreen inputScreen;
    private final CancellationRates cancellationRates;
    private final ReservationParameters parameters;
    private final ReceptionTokens receptionTokens;
    private final TaxRates taxRates;

    ReservationConfirmationScreen(ResumeReservationEntry resumeReservationEntry, CsrfTokens confirmationSignatures,
                                  ReservationScreenCommon screenCommon, ReservationInputScreen inputScreen,
                                  CancellationRates cancellationRates, ReservationParameters parameters,
                                  ReceptionTokens receptionTokens, TaxRates taxRates) {
        this.resumeReservationEntry = resumeReservationEntry;
        this.confirmationSignatures = confirmationSignatures;
        this.screenCommon = screenCommon;
        this.inputScreen = inputScreen;
        this.cancellationRates = cancellationRates;
        this.parameters = parameters;
        this.receptionTokens = receptionTokens;
        this.taxRates = taxRates;
    }

    ReservationQuote quote(ReservationEntryResult.Started started) {
        return ReservationQuote.calculate(started.reservationHoldId(), started.departureId(), started.party(),
            started.adultPrice(), started.childPrice(), taxRates.forDeparture(started.departureDate()));
    }

    static ReservationEntryResult.Started withQuote(ReservationEntryResult.Started started, ReservationQuote quote) {
        return new ReservationEntryResult.Started(started.reservationHoldId(), started.departureId(),
            started.tourName(), started.departureDate(), started.tourType(), quote.adultPrice(), quote.childPrice(),
            started.party(), new ReservationPrice(quote.amounts().inclusive()), started.member(),
            started.bankTransferAvailable(), started.paymentDeadline(), started.bankTransferError(), started.expiresAt());
    }

    String showConfirmation(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                    Confirmation confirmation, String receiptToken, String transferError,
                                    String consentError, String cardReceiptToken, String cancelReceiptToken) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("receiptToken", receiptToken);
        model.addAttribute("confirmationSignature", sign(visitor, confirmation));
        model.addAttribute("transferUnavailableMessage", transferError);
        model.addAttribute("consentError", consentError);
        model.addAttribute("cardErrorMessage", null);
        model.addAttribute("cardReceiptToken", cardReceiptToken);
        model.addAttribute("cancelReceiptToken", cancelReceiptToken);
        model.addAttribute("cancellationTerms",
            ReservationScreenFormat.cancellationTerms(confirmation.reservation().tourType(), cancellationRates));
        screenCommon.addHeader(model, visitor);
        screenCommon.noStore(response);
        return "reservation/confirm";
    }

    String sign(VisitorSession.Current visitor, Confirmation confirmation) {
        return confirmationSignatures.sign(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
            ReservationScreenFormat.signatureContent(confirmation));
    }

    boolean isValidSignature(VisitorSession.Current visitor, Confirmation confirmation, String signature) {
        return confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
            ReservationScreenFormat.signatureContent(confirmation), signature);
    }

    Confirmation submittedConfirmation(VisitorSession.Current visitor, MultiValueMap<String, String> values,
                                        Map<String, String> errors, String action) {
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount"), parameters.maxPartySize()).orElse(null);
        if (requestedParty == null) {
            return null;
        }
        ReservationQuote quote = receptionTokens.quote(visitor.sessionId(), action, values.getFirst("_receiptToken"))
            .orElse(null);
        if (quote == null || !quote.party().equals(requestedParty)) {
            return null;
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.infants(), quote);
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.adults()
            || started.party().children() != requestedParty.children()
            || started.departureId() != com.example.domain.input.WholeNumberInput
                .parse(values.getFirst("departureId")).orElse(0)) {
            return null;
        }
        if (quote.holdId() != started.reservationHoldId()
            || quote.departureId() != started.departureId() || !quote.party().equals(started.party())) {
            return null;
        }
        started = withQuote(started, quote);
        List<ParticipantView> participants = validateParticipants(started, values, errors);
        ReservationContact contact = ReservationContact.parse(
            values.getFirst("contactPhone"), values.getFirst("contactEmail")).orElse(null);
        if (contact == null) {
            errors.put("contact", MessageId.E_00001.text());
        }
        PaymentMethod method = paymentMethod(values.getFirst("paymentMethod"));
        if (method == null) {
            errors.put("paymentMethod", MessageId.E_00001.text());
        }
        LocalDate confirmedDeadline;
        try {
            String deadline = values.getFirst("_confirmedPaymentDeadline");
            confirmedDeadline = (deadline == null || deadline.isBlank()) && method == PaymentMethod.CARD
                ? null : LocalDate.parse(deadline);
        } catch (DateTimeParseException | NullPointerException e) {
            errors.put("paymentDeadline", MessageId.E_00001.text());
            return null;
        }
        if (!errors.isEmpty() || contact == null || method == null) {
            return null;
        }
        return new Confirmation(started, participants, contact, method, confirmedDeadline, quote);
    }

    static ReservationBooking booking(Confirmation confirmation) {
        return new ReservationBooking(confirmation.reservation().reservationHoldId(),
            confirmation.reservation().departureId(), confirmation.reservation().party(), confirmation.contact(),
            confirmation.confirmedPaymentDeadline(), confirmation.participants().stream()
                .map(p -> new ReservationBooking.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                    p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
                .toList());
    }

    List<ParticipantView> validateParticipants(ReservationEntryResult.Started started,
                                                        MultiValueMap<String, String> values,
                                                        Map<String, String> errors) {
        List<ParticipantSlot> slots = inputScreen.participantSlots(started.party(), started.member().participantType());
        List<ParticipantView> participants = new ArrayList<>();
        var member = started.member();
        participants.add(new ParticipantView(1, member.participantType(), member.lastName(), member.firstName(),
            member.lastNameKana(), member.firstNameKana(), Gender.valueOf(member.gender()), member.birthDate()));
        for (int slot = 1; slot < slots.size(); slot++) {
            int index = slot - 1;
            String prefix = "participants[" + index + "].";
            var input = ReservationParticipantInput.parse(values.getFirst(prefix + "lastName"),
                values.getFirst(prefix + "firstName"), values.getFirst(prefix + "lastNameKana"),
                values.getFirst(prefix + "firstNameKana"), values.getFirst(prefix + "gender"),
                values.getFirst(prefix + "birthDate")).orElse(null);
            if (input == null) {
                for (String field : List.of("lastName", "firstName", "lastNameKana", "firstNameKana",
                    "gender", "birthDate")) {
                    errors.put(prefix + field, MessageId.E_00001.text());
                }
                continue;
            }
            if (input.typeAt(started.departureDate(), parameters.adultMinAge(), parameters.childMinAge())
                != slots.get(slot).type()) {
                errors.put(prefix + "birthDate", "出発日時点の年齢区分を確認してください。");
                continue;
            }
            participants.add(new ParticipantView(slot + 1, slots.get(slot).type(), input.lastName(),
                input.firstName(), input.lastNameKana(), input.firstNameKana(), input.gender(), input.birthDate()));
        }
        return List.copyOf(participants);
    }

    static PaymentMethod paymentMethod(String value) {
        if (value == null) {
            return null;
        }
        for (PaymentMethod method : PaymentMethod.values()) {
            if (method.name().equals(value)) {
                return method;
            }
        }
        return null;
    }

    public record ParticipantView(int order, ParticipantType type, String lastName, String firstName,
                                  String lastNameKana, String firstNameKana, Gender gender, java.time.LocalDate birthDate) {
    }

    public record Confirmation(ReservationEntryResult.Started reservation, List<ParticipantView> participants,
                              ReservationContact contact, PaymentMethod paymentMethod,
                              LocalDate confirmedPaymentDeadline, ReservationQuote quote) {
    }
}

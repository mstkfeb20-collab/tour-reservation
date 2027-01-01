package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ConfirmBankReservation;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.session.ReceptionTokens;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationParameters;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import com.example.infrastructure.web.reservation.ReservationConfirmationScreen.Confirmation;
import com.example.infrastructure.web.reservation.ReservationConfirmationScreen.ParticipantView;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public final class ReservationConfirmationController {
    private static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";
    private final ConfirmBankReservation confirmBankReservation;
    private final ResumeReservationEntry resumeReservationEntry;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;
    private final ReservationScreenCommon screenCommon;
    private final ReservationInputScreen inputScreen;
    private final ReservationConfirmationScreen confirmationScreen;
    private final ReservationParameters parameters;

    public ReservationConfirmationController(ConfirmBankReservation confirmBankReservation,
        ResumeReservationEntry resumeReservationEntry, VisitorSession visitors, ReceptionTokens receptionTokens,
        ReservationScreenCommon screenCommon, ReservationInputScreen inputScreen,
        ReservationConfirmationScreen confirmationScreen, ReservationParameters parameters) {
        this.confirmBankReservation = confirmBankReservation;
        this.resumeReservationEntry = resumeReservationEntry;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
        this.screenCommon = screenCommon;
        this.inputScreen = inputScreen;
        this.confirmationScreen = confirmationScreen;
        this.parameters = parameters;
    }

    @MemberRequired
    @PostMapping("/reservations/confirm")
    public String confirm(@RequestParam MultiValueMap<String, String> values,
                          jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount"), parameters.maxPartySize());
        if (requestedParty.isEmpty()) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.get().infants());
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.get().adults()
            || started.party().children() != requestedParty.get().children()) {
            return screenCommon.unavailable(model, response, visitor, screenCommon.rejectionMessage(
                entryResult instanceof ReservationEntryResult.Rejected rejected
                    ? rejected.reason() : ReservationEntryResult.Reason.INVALID_REQUEST));
        }
        Map<String, String> formValues = firstValues(values);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        List<ParticipantView> participants = confirmationScreen.validateParticipants(started, values, fieldErrors);
        ReservationContact contact = ReservationContact.parse(
            values.getFirst("contactPhone"), values.getFirst("contactEmail")).orElse(null);
        if (contact == null) {
            fieldErrors.put("contactPhone", MessageId.E_00001.text());
            fieldErrors.put("contactEmail", MessageId.E_00001.text());
        }

        PaymentMethod paymentMethod = ReservationConfirmationScreen.paymentMethod(values.getFirst("paymentMethod"));
        if (paymentMethod == null) {
            fieldErrors.put("paymentMethod", MessageId.E_00001.text());
        } else if (paymentMethod == PaymentMethod.BANK_TRANSFER && !started.bankTransferAvailable()) {
            fieldErrors.put("paymentMethod", screenCommon.bankTransferMessage(started.bankTransferError()));
        }
        if (!fieldErrors.isEmpty()) {
            return inputScreen.showInput(model, response, visitor, started, values.getFirst("_receiptToken"),
                formValues, fieldErrors);
        }
        var quote = confirmationScreen.quote(started);
        var confirmation = new Confirmation(ReservationConfirmationScreen.withQuote(started, quote),
            participants, contact, paymentMethod, started.paymentDeadline(), quote);
        var accepted = receptionTokens.execute(visitor.sessionId(), CONFIRM_ACTION,
            values.getFirst("_receiptToken"), () -> confirmation);
        if (accepted.isEmpty()) {
            fieldErrors.put("_receiptToken", "この操作はすでに受け付けています。画面を更新してください。");
            return inputScreen.showInput(model, response, visitor, started,
                receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION), formValues, fieldErrors);
        }
        String action = accepted.get().paymentMethod() == PaymentMethod.BANK_TRANSFER
            ? ReservationActions.BOOK : ReservationActions.CARD;
        return confirmationScreen.showConfirmation(model, response, visitor, accepted.get(),
            receptionTokens.issue(visitor.sessionId(), action, quote), null, null, null, null);
    }

    @MemberRequired
    @PostMapping("/reservations/complete")
    public String complete(@RequestParam MultiValueMap<String, String> values,
                           jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        Confirmation confirmation = confirmationScreen.submittedConfirmation(visitor, values, fieldErrors,
            ReservationActions.BOOK);
        if (confirmation == null || !fieldErrors.isEmpty()
            || confirmation.paymentMethod() != PaymentMethod.BANK_TRANSFER
            || !confirmationScreen.isValidSignature(visitor, confirmation, values.getFirst("_confirmationSignature"))) {
            return screenCommon.unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        String receiptToken = values.getFirst("_receiptToken");
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return confirmationScreen.showConfirmation(model, response, visitor, confirmation, receiptToken, null,
                "旅行条件書への同意が必要です。", null, null);
        }
        ReservationBooking booking = ReservationConfirmationScreen.booking(confirmation);
        ReservationConfirmationResult result = confirmBankReservation.confirmBankTransfer(
            visitor.sessionId(), visitor.memberId(), booking, receiptToken);
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            screenCommon.noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.TransferUnavailable unavailable) {
            Confirmation current = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.confirmedPaymentDeadline(),
                confirmation.quote());
            return confirmationScreen.showConfirmation(model, response, visitor, current, null,
                screenCommon.bankTransferMessage(unavailable.messageId()), null,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD, confirmation.quote()),
                receptionTokens.issue(visitor.sessionId(), CancelReservationHold.ACTION));
        }
        if (result instanceof ReservationConfirmationResult.TermsChanged) {
            Confirmation updated = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.reservation().paymentDeadline(),
                confirmation.quote());
            model.addAttribute("termsChangedMessage",
                "振込支払期限が変わりました。内容を確認して、もう一度同意してください。");
            return confirmationScreen.showConfirmation(model, response, visitor, updated,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.BOOK, confirmation.quote()),
                null, null, null, null);
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return screenCommon.unavailable(model, response, visitor, screenCommon.confirmationRejectionMessage(rejected.reason()));
    }

    private static Map<String, String> firstValues(MultiValueMap<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, items) -> {
            if (items != null && !items.isEmpty()) {
                result.put(key, items.get(0));
            }
        });
        return Map.copyOf(result);
    }
}

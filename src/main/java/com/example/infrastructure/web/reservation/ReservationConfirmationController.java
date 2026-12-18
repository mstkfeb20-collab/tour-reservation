package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationEntryResult;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.security.CsrfTokens;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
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
public final class ReservationConfirmationController extends ReservationControllerSupport {
    public ReservationConfirmationController(ReservationControllerDependencies dependencies) {
        super(dependencies);
    }

    @MemberRequired
    @PostMapping("/reservations/confirm")
    public String confirm(@RequestParam MultiValueMap<String, String> values,
                          jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount"));
        if (requestedParty.isEmpty()) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.get().infants());
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.get().adults()
            || started.party().children() != requestedParty.get().children()) {
            return unavailable(model, response, visitor, rejectionMessage(
                entryResult instanceof ReservationEntryResult.Rejected rejected
                    ? rejected.reason() : ReservationEntryResult.Reason.INVALID_REQUEST));
        }
        Map<String, String> formValues = firstValues(values);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        List<ParticipantView> participants = validateParticipants(started, values, fieldErrors);
        ReservationContact contact = ReservationContact.parse(
            values.getFirst("contactPhone"), values.getFirst("contactEmail")).orElse(null);
        if (contact == null) {
            fieldErrors.put("contactPhone", MessageId.E_00001.text());
            fieldErrors.put("contactEmail", MessageId.E_00001.text());
        }
        PaymentMethod paymentMethod = paymentMethod(values.getFirst("paymentMethod"));
        if (paymentMethod == null) {
            fieldErrors.put("paymentMethod", MessageId.E_00001.text());
        } else if (paymentMethod == PaymentMethod.BANK_TRANSFER && !started.bankTransferAvailable()) {
            fieldErrors.put("paymentMethod", bankTransferMessage(started.bankTransferError()));
        }
        if (!fieldErrors.isEmpty()) {
            return showInput(model, response, visitor, started, values.getFirst("_receiptToken"),
                formValues, fieldErrors);
        }
        var confirmation = new Confirmation(started, participants, contact, paymentMethod,
            started.paymentDeadline());
        var accepted = receptionTokens.execute(visitor.sessionId(), CONFIRM_ACTION,
            values.getFirst("_receiptToken"), () -> confirmation);
        if (accepted.isEmpty()) {
            fieldErrors.put("_receiptToken", "この操作はすでに受け付けています。画面を更新してください。");
            return showInput(model, response, visitor, started,
                receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION), formValues, fieldErrors);
        }
        String action = accepted.get().paymentMethod() == PaymentMethod.BANK_TRANSFER
            ? ReservationActions.BOOK : ReservationActions.CARD;
        return showConfirmation(model, response, visitor, accepted.get(),
            receptionTokens.issue(visitor.sessionId(), action), null, null, null, null);
    }

    @MemberRequired
    @PostMapping("/reservations/complete")
    public String complete(@RequestParam MultiValueMap<String, String> values,
                           jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, fieldErrors);
        if (confirmation == null || !fieldErrors.isEmpty()
            || confirmation.paymentMethod() != PaymentMethod.BANK_TRANSFER
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                ReservationScreenFormat.signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        String receiptToken = values.getFirst("_receiptToken");
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showConfirmation(model, response, visitor, confirmation, receiptToken, null,
                "旅行条件書への同意が必要です。", null, null);
        }
        ReservationBooking booking = booking(confirmation);
        ReservationConfirmationResult result = confirmBankReservation.confirmBankTransfer(
            visitor.sessionId(), visitor.memberId(), booking, receiptToken);
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.TransferUnavailable unavailable) {
            Confirmation current = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.reservation().paymentDeadline());
            return showConfirmation(model, response, visitor, current, null,
                bankTransferMessage(unavailable.messageId()), null,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD),
                receptionTokens.issue(visitor.sessionId(), CancelReservationHold.ACTION));
        }
        if (result instanceof ReservationConfirmationResult.TermsChanged) {
            Confirmation updated = new Confirmation(confirmation.reservation(), confirmation.participants(),
                confirmation.contact(), confirmation.paymentMethod(), confirmation.reservation().paymentDeadline());
            return showConfirmation(model, response, visitor, updated,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.BOOK),
                "振込支払期限が変わりました。内容を確認して、もう一度同意してください。", null, null, null);
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return unavailable(model, response, visitor, confirmationRejectionMessage(rejected.reason()));
    }
}

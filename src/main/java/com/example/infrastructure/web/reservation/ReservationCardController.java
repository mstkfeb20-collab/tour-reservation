package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
public final class ReservationCardController extends ReservationControllerSupport {
    public ReservationCardController(ReservationControllerDependencies dependencies) {
        super(dependencies);
    }

    @MemberRequired
    @PostMapping("/reservations/card/input")
    public String cardInput(@RequestParam MultiValueMap<String, String> values,
                            jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                            Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                ReservationScreenFormat.signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showConfirmation(model, response, visitor, confirmation,
                receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD), null,
                "旅行条件書への同意が必要です。", null, null);
        }
        return showCardEntry(model, response, visitor, confirmation, null);
    }

    @MemberRequired
    @PostMapping("/reservations/card")
    public String card(@RequestParam MultiValueMap<String, String> values,
                       jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                ReservationScreenFormat.signatureContent(confirmation), values.getFirst("_confirmationSignature"))) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        if (!"true".equals(values.getFirst("termsAgreed"))) {
            return showCardEntry(model, response, visitor, confirmation, "旅行条件書への同意が必要です。");
        }
        ReservationBooking booking = booking(confirmation);
        ReservationConfirmationResult result = confirmCardReservation.confirm(visitor.sessionId(),
            visitor.memberId(), booking, values.getFirst("paymentToken"), values.getFirst("_receiptToken"));
        return cardResponse(result, model, response, visitor, confirmation);
    }

    @MemberRequired
    @PostMapping("/reservations/card/status")
    public String cardStatus(@RequestParam MultiValueMap<String, String> values,
                             jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                             Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        String receipt = values.getFirst("_receiptToken");
        String orderNo = values.getFirst("paymentOrderNo");
        var accepted = receptionTokens.execute(visitor.sessionId(), "CARD_STATUS", receipt, () -> orderNo);
        if (accepted.isEmpty()) {
            return unavailable(model, response, visitor, "この照会はすでに受け付けています。画面を更新してください。");
        }
        ReservationConfirmationResult result =
            checkCardReservationPayment.check(visitor.sessionId(), visitor.memberId(), accepted.get());
        return cardResponse(result, model, response, visitor, null);
    }

    @MemberRequired
    @PostMapping("/reservations/card/transfer")
    public String switchCardToTransfer(@RequestParam MultiValueMap<String, String> values,
                                       jakarta.servlet.http.HttpServletRequest request,
                                       HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, values.getFirst(VisitorSession.CSRF_PARAMETER));
        Map<String, String> errors = new LinkedHashMap<>();
        Confirmation confirmation = submittedConfirmation(visitor, values, errors);
        if (confirmation == null || !errors.isEmpty() || confirmation.paymentMethod() != PaymentMethod.CARD
            || !confirmationSignatures.isValidSignature(visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
                ReservationScreenFormat.signatureContent(confirmation),
                values.getFirst("_confirmationSignature"))
            || !"true".equals(values.getFirst("termsAgreed"))
            || !confirmation.reservation().bankTransferAvailable()) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        Confirmation transfer = new Confirmation(confirmation.reservation(), confirmation.participants(),
            confirmation.contact(), PaymentMethod.BANK_TRANSFER, confirmation.reservation().paymentDeadline());
        return showConfirmation(model, response, visitor, transfer,
            receptionTokens.issue(visitor.sessionId(), ReservationActions.BOOK), null, null, null, null);
    }

    @MemberRequired
    @org.springframework.web.bind.annotation.GetMapping("/reservations/card/status/{paymentOrderNo}")
    public String cardStatusPage(@org.springframework.web.bind.annotation.PathVariable String paymentOrderNo,
                                 jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response,
                                 Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        if (!checkCardReservationPayment.belongsTo(visitor.memberId(), paymentOrderNo)) {
            return unavailable(model, response, visitor, MessageId.E_00001.text());
        }
        model.addAttribute("paymentOrderNo", paymentOrderNo);
        model.addAttribute("statusReceiptToken", receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
        model.addAttribute("loggedIn", true);
        addHeader(model, visitor);
        noStore(response);
        return "reservation/card-pending";
    }
}

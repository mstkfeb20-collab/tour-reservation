package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ConfirmCardReservation;
import com.example.application.reservation.CheckCardReservationPayment;
import com.example.application.reservation.ConfirmBankReservation;
import com.example.application.reservation.GetReservationCompletion;
import com.example.application.reservation.ReservationActions;
import com.example.application.reservation.StartReservationHold;
import com.example.application.reservation.ResumeReservationEntry;
import com.example.application.reservation.CancelReservationHold;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.reservation.ReservationBooking;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.Gender;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.security.CsrfTokens;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParticipantInput;
import com.example.domain.reservation.ReservationParty;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.MemberDataAuthorization;
import com.example.infrastructure.web.VisitorSession;
import com.example.infrastructure.outbound.SmtpMailOutboundSender;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;

abstract class ReservationControllerSupport {

    protected static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";
    protected static final String CONFIRMATION_SIGNATURE_PURPOSE = "RESERVATION_CONFIRM";

    protected final ConfirmCardReservation confirmCardReservation;
    protected final CheckCardReservationPayment checkCardReservationPayment;
    protected final ConfirmBankReservation confirmBankReservation;
    protected final GetReservationCompletion getReservationCompletion;
    protected final StartReservationHold startReservationHold;
    protected final CancelReservationHold cancelReservationHold;
    protected final ResumeReservationEntry resumeReservationEntry;
    protected final VisitorSession visitors;
    protected final ReceptionTokens receptionTokens;
    protected final CsrfTokens confirmationSignatures;
    protected final MemberDataAuthorization authorization;
    protected final SmtpMailOutboundSender.Settings mailSettings;
    protected final String cardWidgetUrl;

    protected ReservationControllerSupport(ReservationControllerDependencies dependencies) {
        this.confirmCardReservation = dependencies.confirmCardReservation();
        this.checkCardReservationPayment = dependencies.checkCardReservationPayment();
        this.confirmBankReservation = dependencies.confirmBankReservation();
        this.getReservationCompletion = dependencies.getReservationCompletion();
        this.startReservationHold = dependencies.startReservationHold();
        this.cancelReservationHold = dependencies.cancelReservationHold();
        this.resumeReservationEntry = dependencies.resumeReservationEntry();
        this.visitors = dependencies.visitors();
        this.receptionTokens = dependencies.receptionTokens();
        this.confirmationSignatures = dependencies.confirmationSignatures();
        this.authorization = dependencies.authorization();
        this.mailSettings = dependencies.mailSettings();
        this.cardWidgetUrl = allowedCardWidgetUrl(dependencies.cardWidgetUrl());
    }

    protected static String allowedCardWidgetUrl(String value) {
        java.net.URI uri = java.net.URI.create(value);
        String host = uri.getHost();
        String normalizedHost = host == null ? null : host.replace("[", "").replace("]", "");
        boolean localTest = normalizedHost != null && (normalizedHost.equals("localhost")
            || normalizedHost.equals("127.0.0.1") || normalizedHost.equals("::1"));
        boolean reservedDummy = normalizedHost != null && normalizedHost.endsWith(".invalid");
        if ((!localTest && !reservedDummy) || (localTest
            ? !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
            : !"https".equals(uri.getScheme())) || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("カード入力部品のURLは .invalid または localhost に限ります");
        }
        return uri.toString();
    }

    protected String showCardEntry(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                 Confirmation confirmation, String error) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("confirmationSignature", confirmationSignatures.sign(visitor.sessionId(),
            CONFIRMATION_SIGNATURE_PURPOSE, ReservationScreenFormat.signatureContent(confirmation)));
        model.addAttribute("receiptToken", receptionTokens.issue(visitor.sessionId(), ReservationActions.CARD));
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("cardErrorMessage", error);
        model.addAttribute("cardWidgetUrl", cardWidgetUrl);
        model.addAttribute("cancellationTerms",
            ReservationScreenFormat.cancellationTerms(confirmation.reservation().tourType()));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/card";
    }

    protected String cardResponse(ReservationConfirmationResult result, Model model, HttpServletResponse response,
                                VisitorSession.Current visitor, Confirmation confirmation) {
        if (result instanceof ReservationConfirmationResult.Completed completed) {
            noStore(response);
            return "redirect:/reservations/completed/" + completed.reservationNo();
        }
        if (result instanceof ReservationConfirmationResult.CardFailed) {
            if (confirmation != null) {
                return showCardEntry(model, response, visitor, confirmation,
                    "カード決済が完了しませんでした。カード情報を再入力するか、振込に切り替えてください。");
            }
            model.addAttribute("resultMessage", "カード決済が完了しませんでした。予約は成立していません。");
            model.addAttribute("loggedIn", true);
            addHeader(model, visitor);
            noStore(response);
            return "reservation/card-result";
        }
        if (result instanceof ReservationConfirmationResult.CardPending pending) {
            model.addAttribute("paymentOrderNo", pending.paymentOrderNo());
            try {
                model.addAttribute("statusReceiptToken",
                    receptionTokens.issue(visitor.sessionId(), "CARD_STATUS"));
                model.addAttribute("loggedIn", true);
                addHeader(model, visitor);
            } catch (RuntimeException e) {
                noStore(response);
                return "redirect:/reservations/card/status/" + pending.paymentOrderNo();
            }
            noStore(response);
            return "reservation/card-pending";
        }
        if (result instanceof ReservationConfirmationResult.CardCancelled) {
            model.addAttribute("resultMessage", "催行中止または退会のため予約は成立せず、カード決済を全額取り消しました。");
            model.addAttribute("loggedIn", false);
            noStore(response);
            return "reservation/card-result";
        }
        ReservationConfirmationResult.Rejected rejected = (ReservationConfirmationResult.Rejected) result;
        return unavailable(model, response, visitor, confirmationRejectionMessage(rejected.reason()));
    }

    protected String showInput(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                             ReservationEntryResult.Started started, String receiptToken,
                             Map<String, String> values, Map<String, String> fieldErrors) {
        model.addAttribute("reservation", started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", values);
        model.addAttribute("fieldErrors", fieldErrors);
        List<String> summary = fieldErrors.entrySet().stream()
            .map(error -> errorLabel(error.getKey()) + "：" + error.getValue()).toList();
        model.addAttribute("errorHeadline", "入力内容にエラーが" + summary.size() + "件あります。");
        model.addAttribute("errorSummary", summary);
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receiptToken);
        addHeader(model, visitor);
        model.addAttribute("bankTransferErrorMessage", bankTransferMessage(started.bankTransferError()));
        noStore(response);
        return "reservation/input";
    }

    protected String unavailable(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                              String message) {
        model.addAttribute("errorMessage", message);
        model.addAttribute("errorHeadline", "予約入力を開始できません。");
        model.addAttribute("errorSummary", List.of(message));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/unavailable";
    }

    protected String showConfirmation(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                                    Confirmation confirmation, String receiptToken, String transferError,
                                    String consentError, String cardReceiptToken, String cancelReceiptToken) {
        model.addAttribute("confirmation", confirmation);
        model.addAttribute("receiptToken", receiptToken);
        model.addAttribute("confirmationSignature", confirmationSignatures.sign(
            visitor.sessionId(), CONFIRMATION_SIGNATURE_PURPOSE,
            ReservationScreenFormat.signatureContent(confirmation)));
        model.addAttribute("transferUnavailableMessage", transferError);
        model.addAttribute("consentError", consentError);
        model.addAttribute("cardErrorMessage", null);
        model.addAttribute("cardReceiptToken", cardReceiptToken);
        model.addAttribute("cancelReceiptToken", cancelReceiptToken);
        model.addAttribute("cancellationTerms",
            ReservationScreenFormat.cancellationTerms(confirmation.reservation().tourType()));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/confirm";
    }

    protected Confirmation submittedConfirmation(VisitorSession.Current visitor, MultiValueMap<String, String> values,
                                               Map<String, String> errors) {
        var requestedParty = ReservationParty.parse(values.getFirst("adultCount"), values.getFirst("childCount"),
            values.getFirst("infantCount")).orElse(null);
        if (requestedParty == null) {
            return null;
        }
        ReservationEntryResult entryResult = resumeReservationEntry.resume(visitor.sessionId(), visitor.memberId(),
            requestedParty.infants());
        if (!(entryResult instanceof ReservationEntryResult.Started started)
            || started.party().adults() != requestedParty.adults()
            || started.party().children() != requestedParty.children()
            || started.departureId() != com.example.domain.input.WholeNumberInput
                .parse(values.getFirst("departureId")).orElse(0)) {
            return null;
        }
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
            confirmedDeadline = LocalDate.parse(values.getFirst("_confirmedPaymentDeadline"));
        } catch (DateTimeParseException | NullPointerException e) {
            errors.put("paymentDeadline", MessageId.E_00001.text());
            return null;
        }
        if (!errors.isEmpty() || contact == null || method == null) {
            return null;
        }
        return new Confirmation(started, participants, contact, method, confirmedDeadline);
    }

    protected static ReservationBooking booking(Confirmation confirmation) {
        return new ReservationBooking(confirmation.reservation().reservationHoldId(),
            confirmation.reservation().departureId(), confirmation.reservation().party(), confirmation.contact(),
            confirmation.confirmedPaymentDeadline(), confirmation.participants().stream()
                .map(p -> new ReservationBooking.Participant(p.order(), p.type(), p.lastName(), p.firstName(),
                    p.lastNameKana(), p.firstNameKana(), p.gender(), p.birthDate()))
                .toList());
    }

    protected List<ParticipantView> validateParticipants(ReservationEntryResult.Started started,
                                                        MultiValueMap<String, String> values,
                                                        Map<String, String> errors) {
        List<ParticipantSlot> slots = participantSlots(started.party(), started.member().participantType());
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
            if (input.typeAt(started.departureDate()) != slots.get(slot).type()) {
                errors.put(prefix + "birthDate", "出発日時点の年齢区分を確認してください。");
                continue;
            }
            participants.add(new ParticipantView(slot + 1, slots.get(slot).type(), input.lastName(),
                input.firstName(), input.lastNameKana(), input.firstNameKana(), input.gender(), input.birthDate()));
        }
        return List.copyOf(participants);
    }

    protected static PaymentMethod paymentMethod(String value) {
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

    protected static Map<String, String> firstValues(MultiValueMap<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, items) -> {
            if (items != null && !items.isEmpty()) {
                result.put(key, items.get(0));
            }
        });
        return Map.copyOf(result);
    }

    protected static String errorLabel(String field) {
        if (field.startsWith("participants[")) {
            return "参加者情報";
        }
        return switch (field) {
            case "contactPhone" -> "電話番号";
            case "contactEmail" -> "メールアドレス";
            case "paymentMethod" -> "支払方法";
            default -> "入力内容";
        };
    }

    protected void addHeader(Model model, VisitorSession.Current visitor) {
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), "LOGOUT") : null);
    }

    protected static List<ParticipantSlot> participantSlots(ReservationParty party, ParticipantType firstType) {
        List<ParticipantSlot> slots = new ArrayList<>();
        slots.add(new ParticipantSlot(1, firstType, true));
        int adults = party.adults() - (firstType == ParticipantType.ADULT ? 1 : 0);
        int children = party.children() - (firstType == ParticipantType.CHILD ? 1 : 0);
        int infants = party.infants() - (firstType == ParticipantType.INFANT ? 1 : 0);
        int order = 2;
        order = addSlots(slots, order, ParticipantType.ADULT, adults);
        order = addSlots(slots, order, ParticipantType.CHILD, children);
        addSlots(slots, order, ParticipantType.INFANT, infants);
        return List.copyOf(slots);
    }

    protected static int addSlots(List<ParticipantSlot> slots, int order, ParticipantType type, int count) {
        for (int i = 0; i < count; i++) {
            slots.add(new ParticipantSlot(order++, type, false));
        }
        return order;
    }

    protected static String rejectionMessage(ReservationEntryResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case MEMBER_HOLD_EXISTS ->
                "別の予約を仮押さえ中です。予約入力を続ける前に前の仮押さえを確認してください。";
            case SESSION_EXPIRED ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED ->
                "この操作はすでに受け付けています。画面を更新してください。";
            case MEMBER_UNAVAILABLE ->
                "会員情報を確認できません。ログインし直してください。";
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
        };
    }

    protected static String bankTransferMessage(String messageId) {
        if (messageId == null) {
            return null;
        }
        if (MessageId.E_00010.id().equals(messageId)) {
            return MessageId.E_00010.text();
        }
        if (MessageId.E_00006.id().equals(messageId)) {
            return MessageId.E_00006.text();
        }
        if (MessageId.E_00011.id().equals(messageId)) {
            return MessageId.E_00011.text();
        }
        return MessageId.E_00012.id().equals(messageId) ? MessageId.E_00012.text() : null;
    }

    protected static String confirmationRejectionMessage(ReservationConfirmationResult.Reason reason) {
        return switch (reason) {
            case DEPARTURE_UNAVAILABLE, SEATS_UNAVAILABLE ->
                MessageId.E_00003.text();
            case SESSION_EXPIRED, MEMBER_UNAVAILABLE ->
                "セッションが切れました。ログインし直してください。";
            case REQUEST_ALREADY_USED, HOLD_UNAVAILABLE ->
                MessageId.E_00004.text();
            case INVALID_REQUEST ->
                MessageId.E_00001.text();
            case RESERVATION_NUMBER_UNAVAILABLE ->
                MessageId.S_00001.text();
        };
    }

    protected static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    public record ParticipantSlot(int order, ParticipantType type, boolean member) {
    }

    public record ParticipantView(int order, ParticipantType type, String lastName, String firstName,
                                  String lastNameKana, String firstNameKana, Gender gender, java.time.LocalDate birthDate) {
    }

    public record Confirmation(ReservationEntryResult.Started reservation, List<ParticipantView> participants,
                              ReservationContact contact, PaymentMethod paymentMethod,
                              LocalDate confirmedPaymentDeadline) {
    }
}

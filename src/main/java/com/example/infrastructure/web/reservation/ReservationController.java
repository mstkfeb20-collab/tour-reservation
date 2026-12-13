package com.example.infrastructure.web.reservation;

import com.example.application.reservation.ReservationEntry;
import com.example.application.reservation.ReservationEntryResult;
import com.example.application.session.ReceptionTokens;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.Gender;
import com.example.domain.code.PaymentMethod;
import com.example.domain.message.MessageId;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationParticipantInput;
import com.example.domain.reservation.ReservationParty;
import com.example.infrastructure.web.MemberRequired;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.util.MultiValueMap;

@Controller
public class ReservationController {

    private static final String CONFIRM_ACTION = "RESERVATION_CONFIRM";

    private final ReservationEntry entry;
    private final VisitorSession visitors;
    private final ReceptionTokens receptionTokens;

    public ReservationController(ReservationEntry entry, VisitorSession visitors, ReceptionTokens receptionTokens) {
        this.entry = entry;
        this.visitors = visitors;
        this.receptionTokens = receptionTokens;
    }

    @MemberRequired
    @PostMapping("/reservations/new")
    public String start(@RequestParam(name = "departureId", required = false) String departureId,
                        @RequestParam(name = "adultCount", required = false) String adultCount,
                        @RequestParam(name = "childCount", required = false) String childCount,
                        @RequestParam(name = "infantCount", required = false) String infantCount,
                        @RequestParam(name = "replaceExisting", defaultValue = "false") boolean replaceExisting,
                        @RequestParam(name = "_csrf", required = false) String csrfToken,
                        @RequestParam(name = "_receiptToken", required = false) String receiptToken,
                        jakarta.servlet.http.HttpServletRequest request, HttpServletResponse response, Model model) {
        VisitorSession.Current visitor = visitors.resolve(request, response);
        visitors.requireCsrf(visitor, csrfToken);
        var parsedDepartureId = com.example.domain.input.WholeNumberInput.parse(departureId);
        var party = ReservationParty.parse(adultCount, childCount, infantCount);
        if (parsedDepartureId.isEmpty() || parsedDepartureId.getAsLong() < 1 || party.isEmpty()) {
            model.addAttribute("errorMessage", MessageId.E_00001.text());
            model.addAttribute("errorHeadline", "入力内容にエラーがあります。");
            model.addAttribute("errorSummary", List.of("人数：" + MessageId.E_00001.text()));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        ReservationEntryResult result = entry.start(visitor.sessionId(), visitor.memberId(),
            parsedDepartureId.getAsLong(), party.get(), receiptToken, replaceExisting);
        if (result instanceof ReservationEntryResult.ExistingHold existingHold) {
            model.addAttribute("existingHold", existingHold);
            model.addAttribute("startReceiptToken", receiptToken);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("loggedIn", true);
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/hold-conflict";
        }
        if (result instanceof ReservationEntryResult.Rejected rejected) {
            model.addAttribute("errorMessage", rejectionMessage(rejected.reason()));
            model.addAttribute("errorHeadline", "予約入力を開始できません。");
            model.addAttribute("errorSummary", List.of(rejectionMessage(rejected.reason())));
            model.addAttribute("loggedIn", true);
            model.addAttribute("csrfToken", visitors.csrfToken(visitor));
            model.addAttribute("logoutReceiptToken",
                receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
            noStore(response);
            return "reservation/unavailable";
        }

        var started = (ReservationEntryResult.Started) result;
        model.addAttribute("reservation", started);
        model.addAttribute("participantSlots", participantSlots(started.party(), started.member().participantType()));
        model.addAttribute("formValues", Map.of());
        model.addAttribute("fieldErrors", Map.of());
        model.addAttribute("errorHeadline", null);
        model.addAttribute("errorSummary", List.of());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("confirmReceiptToken", receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION));
        model.addAttribute("loggedIn", true);
        model.addAttribute("logoutReceiptToken", receptionTokens.issue(visitor.sessionId(), "LOGOUT"));
        model.addAttribute("bankTransferErrorMessage", bankTransferMessage(started.bankTransferError()));
        noStore(response);
        return "reservation/input";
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
        ReservationEntryResult entryResult = entry.resume(visitor.sessionId(), visitor.memberId(),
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

        var confirmation = new Confirmation(started, participants, contact, paymentMethod);
        var accepted = receptionTokens.execute(visitor.sessionId(), CONFIRM_ACTION,
            values.getFirst("_receiptToken"), () -> confirmation);
        if (accepted.isEmpty()) {
            fieldErrors.put("_receiptToken", "この操作はすでに受け付けています。画面を更新してください。");
            return showInput(model, response, visitor, started,
                receptionTokens.issue(visitor.sessionId(), CONFIRM_ACTION), formValues, fieldErrors);
        }
        model.addAttribute("confirmation", accepted.get());
        addHeader(model, visitor);
        noStore(response);
        return "reservation/confirm";
    }

    private String showInput(Model model, HttpServletResponse response, VisitorSession.Current visitor,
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

    private String unavailable(Model model, HttpServletResponse response, VisitorSession.Current visitor,
                              String message) {
        model.addAttribute("errorMessage", message);
        model.addAttribute("errorHeadline", "予約入力を開始できません。");
        model.addAttribute("errorSummary", List.of(message));
        addHeader(model, visitor);
        noStore(response);
        return "reservation/unavailable";
    }

    private List<ParticipantView> validateParticipants(ReservationEntryResult.Started started,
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

    private static PaymentMethod paymentMethod(String value) {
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

    private static Map<String, String> firstValues(MultiValueMap<String, String> values) {
        Map<String, String> result = new LinkedHashMap<>();
        values.forEach((key, items) -> {
            if (items != null && !items.isEmpty()) {
                result.put(key, items.get(0));
            }
        });
        return Map.copyOf(result);
    }

    private static String errorLabel(String field) {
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

    private void addHeader(Model model, VisitorSession.Current visitor) {
        model.addAttribute("loggedIn", visitor.isLoggedIn());
        model.addAttribute("csrfToken", visitors.csrfToken(visitor));
        model.addAttribute("logoutReceiptToken",
            visitor.isLoggedIn() ? receptionTokens.issue(visitor.sessionId(), "LOGOUT") : null);
    }

    private static List<ParticipantSlot> participantSlots(ReservationParty party, ParticipantType firstType) {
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

    private static int addSlots(List<ParticipantSlot> slots, int order, ParticipantType type, int count) {
        for (int i = 0; i < count; i++) {
            slots.add(new ParticipantSlot(order++, type, false));
        }
        return order;
    }

    private static String rejectionMessage(ReservationEntryResult.Reason reason) {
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

    private static String bankTransferMessage(String messageId) {
        if (messageId == null) {
            return null;
        }
        if (MessageId.E_00006.id().equals(messageId)) {
            return MessageId.E_00006.text();
        }
        if (MessageId.E_00011.id().equals(messageId)) {
            return MessageId.E_00011.text();
        }
        return MessageId.E_00012.id().equals(messageId) ? MessageId.E_00012.text() : null;
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    public record ParticipantSlot(int order, ParticipantType type, boolean member) {
    }

    public record ParticipantView(int order, ParticipantType type, String lastName, String firstName,
                                  String lastNameKana, String firstNameKana, Gender gender, java.time.LocalDate birthDate) {
    }

    public record Confirmation(ReservationEntryResult.Started reservation, List<ParticipantView> participants,
                              ReservationContact contact, PaymentMethod paymentMethod) {
    }
}

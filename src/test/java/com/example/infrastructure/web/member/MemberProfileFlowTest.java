package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.application.member.MemberProfileChange;
import com.example.application.session.ReceptionTokens;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.member.MemberProfileStore;
import com.example.domain.session.SessionIds;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@Tag("REQ-21003")
@DisplayName("会員情報変更の画面と処理（SC-12）")
class MemberProfileFlowTest extends LoginWebTestSupport {

    private static final String PASSWORD = "Passw0rd!";
    private static final Pattern RECEIPT = Pattern.compile("name=\"_receiptToken\" value=\"([^\"]+)\"");

    @Autowired private MemberProfileStore memberStore;
    @Autowired private ReceptionTokens tokens;
    @Autowired private VisitorSession visitors;
    @Autowired private TransactionBoundary tx;

    private record ProfileVisit(Cookie session, String csrf, String receiptToken) {
    }

    private String email(String prefix) {
        return prefix + "-" + UUID.randomUUID() + "@example.com";
    }

    private Cookie loginMember(String address) throws Exception {
        register(address, PASSWORD);
        return loginExistingMember(address);
    }

    private String renderProfileScreen() throws Exception {
        Cookie session = loginMember(email("screen"));
        return mvc.perform(get("/members/profile").cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private static List<String> labelIds(String html) {
        Matcher matcher = Pattern.compile("<label\\s+for=\"([^\"]+)\"").matcher(html);
        List<String> ids = new ArrayList<>();
        while (matcher.find()) {
            ids.add(matcher.group(1));
        }
        return ids;
    }

    private static String control(String html, String name) {
        Matcher matcher = Pattern.compile("<(?:input|select)\\b(?=[^>]*\\bname=\"" + Pattern.quote(name)
            + "\")[^>]*>").matcher(html);
        assertThat(matcher.find()).as(name).isTrue();
        return matcher.group().replaceAll("\\s+value=\"[^\"]*\"", "");
    }

    private Cookie loginExistingMember(String address) throws Exception {
        Visit visit = open("/members/profile");
        MvcResult result = mvc.perform(login(visit, address, PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        return result.getResponse().getCookie(VisitorSession.COOKIE_NAME);
    }

    private ProfileVisit openProfile(Cookie session) throws Exception {
        MvcResult result = mvc.perform(get("/members/profile").cookie(session))
            .andExpect(status().isOk()).andReturn();
        return new ProfileVisit(session, csrf(result), receiptToken(result, "/members/profile/confirm"));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder confirm(
        ProfileVisit visit, String email, String phone, String currentPassword, String password, String confirm) {
        return post("/members/profile/confirm").cookie(visit.session()).param("_csrf", visit.csrf())
            .param("_receiptToken", visit.receiptToken())
            .param("lastName", "佐藤").param("firstName", "花子")
            .param("lastNameKana", "サトウ").param("firstNameKana", "ハナコ")
            .param("birthDate", "1990-02-03").param("gender", "FEMALE")
            .param("postalCode", "１５０－０００１").param("address", "東京都渋谷区")
            .param("phone", phone).param("email", email)
            .param("currentPassword", currentPassword).param("password", password)
            .param("passwordConfirm", confirm);
    }

    private MvcResult update(ProfileVisit visit, MvcResult confirmation) throws Exception {
        return mvc.perform(post("/members/profile/update").cookie(visit.session())
                .param("_csrf", csrf(confirmation))
                .param("_receiptToken", receiptToken(confirmation, "/members/profile/update")))
            .andReturn();
    }

    private static String receiptToken(MvcResult result, String action) throws Exception {
        String body = result.getResponse().getContentAsString();
        int formStart = body.indexOf("action=\"" + action + "\"");
        assertThat(formStart).isGreaterThanOrEqualTo(0);
        int formEnd = body.indexOf("</form>", formStart);
        Matcher matcher = RECEIPT.matcher(body.substring(formStart, formEnd));
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private long memberId(String address) {
        return jdbc.queryForObject("SELECT member_id FROM member WHERE email = ?", Long.class, address);
    }

    @Test
    @Tag("S-21-003/D-02007/1")
    @DisplayName("会員情報変更画面に性別の選択肢を表示する")
    void showsGenderChoicesOnProfileScreen() throws Exception {
        String body = renderProfileScreen();
        int start = body.indexOf("<select id=\"gender\"");
        int end = body.indexOf("</select>", start);

        assertThat(start).isGreaterThanOrEqualTo(0);
        assertThat(end).isGreaterThan(start);
        assertThat(body.substring(start, end)).contains(
            "<option value=\"MALE\"", ">男性</option>",
            "<option value=\"FEMALE\"", ">女性</option>",
            "<option value=\"NOT_DISCLOSED\"", ">回答しない</option>");
    }

    @Test
    @Tag("S-21-003/D-03008/1")
    @DisplayName("会員情報変更画面に数値入力欄を設けない")
    void hasNoNumericInputOnProfileScreen() throws Exception {
        String body = renderProfileScreen();

        assertThat(Pattern.compile("<input\\b[^>]*\\btype=\"number\"").matcher(body).find()).isFalse();
    }

    @Test
    @Tag("S-21-003/D-11012/1")
    @DisplayName("会員情報変更画面にファイル入力欄を設けない")
    void hasNoFileInputOnProfileScreen() throws Exception {
        String body = renderProfileScreen();

        assertThat(Pattern.compile("<input\\b[^>]*\\btype=\"file\"").matcher(body).find()).isFalse();
    }

    @Test
    @Tag("S-21-003/D-02009/1")
    @DisplayName("会員情報変更画面は会員登録と共通の入力レイアウトを使う")
    void sharesMemberInputLayoutWithRegistrationScreen() throws Exception {
        String profile = renderProfileScreen();
        String registration = mvc.perform(get("/members/new")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        List<String> commonFields = List.of("lastName", "firstName", "lastNameKana", "firstNameKana",
            "birthDate", "gender", "postalCode", "address", "phone", "email");

        assertThat(labelIds(profile)).containsSubsequence(commonFields.toArray(String[]::new));
        assertThat(labelIds(registration)).containsSubsequence(commonFields.toArray(String[]::new));
        for (String field : commonFields) {
            assertThat(control(profile, field)).isEqualTo(control(registration, field));
        }
    }

    @Test
    @Tag("S-26-003/D-15001/1")
    @Tag("S-22-003/D-11002/1")
    @Tag("S-16-022/D-05004/1")
    @DisplayName("本人の会員情報を確認・更新し、変更後のメールで次回ログインできる")
    void updatesOwnProfileAndUsesChangedEmailForNextLogin() throws Exception {
        String oldEmail = email("profile");
        String newEmail = email("updated");
        Cookie session = loginMember(oldEmail);
        long memberId = memberId(oldEmail);
        jdbc.update("UPDATE member SET status = 'LOCKED', failed_login_count = 3, "
            + "locked_until = clock_timestamp() + INTERVAL '1 hour' WHERE member_id = ?", memberId);
        ProfileVisit input = openProfile(session);

        MvcResult inputPage = mvc.perform(get("/members/profile").cookie(session))
            .andExpect(status().isOk()).andReturn();
        String inputBody = inputPage.getResponse().getContentAsString();
        assertThat(inputBody).contains(oldEmail, "name=\"currentPassword\"", "name=\"password\"",
            "name=\"passwordConfirm\"", "確認へ進む", "b.disabled=true;")
            .doesNotContain(PASSWORD);

        MvcResult confirmation = mvc.perform(confirm(input, newEmail, "090-1111-2222", "", "", ""))
            .andExpect(status().isOk()).andReturn();
        String confirmationBody = confirmation.getResponse().getContentAsString();
        assertThat(confirmationBody).contains(newEmail, "変更しない").doesNotContain(PASSWORD);
        assertThat(jdbc.queryForObject("SELECT expected_password_hash IS NULL AND new_password_hash IS NULL "
            + "FROM profile_change_draft WHERE session_hash = ?", Boolean.class,
            SessionIds.hash(session.getValue()))).isTrue();

        MvcResult updated = update(input, confirmation);
        assertThat(updated.getResponse().getStatus()).isEqualTo(302);
        assertThat(updated.getResponse().getHeader("Location")).isEqualTo("/members/profile/complete");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE email = ?", String.class, newEmail))
            .isEqualTo(newEmail);
        assertThat(jdbc.queryForObject("SELECT phone FROM member WHERE email = ?", String.class, newEmail))
            .isEqualTo("09011112222");
        assertThat(jdbc.queryForObject("SELECT postal_code FROM member WHERE email = ?", String.class, newEmail))
            .isEqualTo("1500001");
        assertThat(jdbc.queryForObject("SELECT status FROM member WHERE member_id = ?", String.class, memberId))
            .isEqualTo("LOCKED");
        assertThat(jdbc.queryForObject("SELECT failed_login_count FROM member WHERE member_id = ?",
            Integer.class, memberId)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT locked_until > clock_timestamp() FROM member WHERE member_id = ?",
            Boolean.class, memberId)).isTrue();
        jdbc.update("UPDATE member SET status = 'ACTIVE', failed_login_count = 0, locked_until = NULL "
            + "WHERE member_id = ?", memberId);

        String complete = mvc.perform(get("/members/profile/complete").cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(complete).contains("会員情報変更が完了しました", "href=\"/mypage\"");

        Visit nextLogin = open("/members/profile");
        assertThat(mvc.perform(login(nextLogin, newEmail, PASSWORD)).andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getHeader("Location")).isEqualTo("/members/profile");
    }

    @Test
    @Tag("S-09-001/D-19004/2")
    @Tag("S-22-003/D-01010/1")
    @Tag("S-16-022/D-05001/1")
    @Tag("S-16-022/D-05010/1")
    @Tag("S-16-022/D-05015/1")
    @DisplayName("確認を行ったインスタンスとは別のインスタンスで会員情報を変更する")
    void updatesProfileOnAnotherInstance() throws Exception {
        String oldEmail = email("profile-shared");
        String newEmail = email("profile-shared-updated");
        Cookie session = loginMember(oldEmail);
        ProfileVisit input = openProfile(session);

        MvcResult confirmation = mvc.perform(confirm(input, newEmail, "090-1111-2222", "", "", ""))
            .andExpect(status().isOk()).andReturn();
        String sessionHash = SessionIds.hash(session.getValue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, sessionHash)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT created_by = ? AND updated_by = ? "
                + "FROM profile_change_draft WHERE session_hash = ?", Boolean.class,
            Long.toString(memberId(oldEmail)), Long.toString(memberId(oldEmail)), sessionHash)).isTrue();
        assertThat(jdbc.queryForObject("SELECT expires_at > clock_timestamp() + interval '29 minutes' "
            + "FROM profile_change_draft WHERE session_hash = ?", Boolean.class, sessionHash)).isTrue();

        PendingMemberChanges secondPending = new PendingMemberChanges(jdbc);
        MemberProfileChange secondChange = new MemberProfileChange(memberStore, secondPending, hasher, tx);
        MockMvc secondInstance = MockMvcBuilders.standaloneSetup(
            new MemberProfileController(secondChange, tokens, visitors, secondPending)).build();
        MvcResult result = secondInstance.perform(post("/members/profile/update").cookie(session)
                .param("_csrf", csrf(confirmation))
                .param("_receiptToken", receiptToken(confirmation, "/members/profile/update")))
            .andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/members/profile/complete");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE email = ?", String.class, newEmail))
            .isEqualTo(newEmail);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, sessionHash)).isZero();
    }

    @Test
    @Tag("S-16-022/D-05003/1")
    @DisplayName("会員または共有セッションの削除で確認待ちも削除する")
    void deletesDraftWithMemberOrSession() throws Exception {
        String memberEmail = email("profile-member-delete");
        Cookie memberSession = loginMember(memberEmail);
        ProfileVisit memberInput = openProfile(memberSession);
        mvc.perform(confirm(memberInput, email("member-delete-new"),
                "090-1111-2222", "", "", ""))
            .andExpect(status().isOk());
        String memberHash = SessionIds.hash(memberSession.getValue());
        long memberId = memberId(memberEmail);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, memberHash)).isEqualTo(1);

        String anotherEmail = email("profile-session-delete");
        Cookie anotherSession = loginMember(anotherEmail);
        ProfileVisit anotherInput = openProfile(anotherSession);
        mvc.perform(confirm(anotherInput, email("session-delete-new"),
                "090-2222-3333", "", "", ""))
            .andExpect(status().isOk());
        String anotherHash = SessionIds.hash(anotherSession.getValue());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, anotherHash)).isEqualTo(1);

        jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, memberHash)).isZero();
        jdbc.update("DELETE FROM app_session WHERE session_hash = ?", anotherHash);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ?",
            Integer.class, anotherHash)).isZero();
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @Tag("S-26-003/D-15003/1")
    @DisplayName("他会員とのメール重複は項目別エラーになり保存しない")
    void rejectsEmailUsedByAnotherMember() throws Exception {
        String ownerEmail = email("owner");
        String duplicateEmail = email("duplicate");
        long ownerId = register(ownerEmail, PASSWORD);
        register(duplicateEmail, PASSWORD);
        Cookie session = loginExistingMember(ownerEmail);
        ProfileVisit input = openProfile(session);

        MvcResult confirmation = mvc.perform(confirm(input, " " + duplicateEmail + " ", "090-1111-2222",
                "", "", ""))
            .andExpect(status().isOk()).andReturn();
        MvcResult rejected = update(input, confirmation);

        assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(rejected.getResponse().getContentAsString()).contains("メールアドレス：入力内容を確認してください。");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE member_id = ?", String.class, ownerId))
            .isEqualTo(ownerEmail);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE email = ?", Integer.class, duplicateEmail))
            .isEqualTo(1);
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @Tag("S-26-003/D-15003/2")
    @DisplayName("誤った現在パスワードは変更を拒否し、パスワードを画面へ戻さない")
    void rejectsWrongCurrentPassword() throws Exception {
        String address = email("password");
        long memberId = register(address, PASSWORD);
        Cookie session = loginExistingMember(address);
        ProfileVisit input = openProfile(session);

        String body = mvc.perform(confirm(input, email("changed"), "090-1111-2222",
                "Wrongpass1", "Newpass123", "Newpass123"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("現在のパスワード：入力内容を確認してください。")
            .doesNotContain("Wrongpass1").doesNotContain("Newpass123");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE member_id = ?", String.class, memberId))
            .isEqualTo(address);
        assertThat(hasher.matches(PASSWORD, jdbc.queryForObject(
            "SELECT password_hash FROM member WHERE member_id = ?", String.class, memberId))).isTrue();
    }

    @Test
    @Tag("S-26-003/D-15001/6")
    @Tag("S-26-003/D-15003/2")
    @Tag("S-16-022/D-05001/2")
    @DisplayName("正しい現在パスワードを確認して新しいパスワードへ変更する")
    void changesPasswordAfterVerifyingCurrentPassword() throws Exception {
        String address = email("password-change");
        long memberId = register(address, PASSWORD);
        Cookie session = loginExistingMember(address);
        ProfileVisit input = openProfile(session);

        MvcResult confirmation = mvc.perform(confirm(input, address, "090-1111-2222",
                PASSWORD, "Newpass123", "Newpass123"))
            .andExpect(status().isOk()).andReturn();
        assertThat(confirmation.getResponse().getContentAsString())
            .contains("変更する").doesNotContain(PASSWORD).doesNotContain("Newpass123");
        String sessionHash = SessionIds.hash(session.getValue());
        String expectedHash = jdbc.queryForObject("SELECT expected_password_hash FROM profile_change_draft "
            + "WHERE session_hash = ?", String.class, sessionHash);
        String newHash = jdbc.queryForObject("SELECT new_password_hash FROM profile_change_draft "
            + "WHERE session_hash = ?", String.class, sessionHash);
        assertThat(hasher.matches(PASSWORD, expectedHash)).isTrue();
        assertThat(hasher.matches("Newpass123", newHash)).isTrue();
        assertThat(expectedHash).doesNotContain(PASSWORD);
        assertThat(newHash).doesNotContain("Newpass123");
        assertThat(update(input, confirmation).getResponse().getStatus()).isEqualTo(302);

        String hash = jdbc.queryForObject("SELECT password_hash FROM member WHERE member_id = ?",
            String.class, memberId);
        assertThat(hasher.matches("Newpass123", hash)).isTrue();
        assertThat(hasher.matches(PASSWORD, hash)).isFalse();
        Visit oldLogin = open(null);
        assertThat(mvc.perform(login(oldLogin, address, PASSWORD)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).contains("メールアドレスまたはパスワードが違います。");
        Visit newLogin = open("/members/profile");
        assertThat(mvc.perform(login(newLogin, address, "Newpass123")).andExpect(status().is3xxRedirection())
            .andReturn().getResponse().getHeader("Location")).isEqualTo("/members/profile");
    }

    @Test
    @Tag("S-16-022/D-05002/1")
    @Tag("S-16-022/D-05012/1")
    @Tag("S-16-022/D-05015/1")
    @Tag("S-22-003/D-01010/1")
    @DisplayName("古い確認画面と期限切れの確認待ちは変更に使えない")
    void rejectsStaleAndExpiredDrafts() throws Exception {
        String address = email("profile-draft-expiry");
        String staleEmail = email("stale");
        String currentEmail = email("current");
        Cookie session = loginMember(address);
        ProfileVisit firstInput = openProfile(session);
        MvcResult staleConfirmation = mvc.perform(confirm(firstInput, staleEmail, "090-1111-2222", "", "", ""))
            .andExpect(status().isOk()).andReturn();

        ProfileVisit secondInput = openProfile(session);
        MvcResult currentConfirmation = mvc.perform(confirm(secondInput, currentEmail, "090-2222-3333", "", "", ""))
            .andExpect(status().isOk()).andReturn();
        assertThat(update(firstInput, staleConfirmation).getResponse().getRedirectedUrl())
            .isEqualTo("/members/profile");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE email = ?", String.class, address))
            .isEqualTo(address);

        jdbc.update("UPDATE profile_change_draft SET expires_at = clock_timestamp() - interval '1 second' "
            + "WHERE session_hash = ?", SessionIds.hash(session.getValue()));
        assertThat(update(secondInput, currentConfirmation).getResponse().getRedirectedUrl())
            .isEqualTo("/members/profile");
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE email = ?", String.class, address))
            .isEqualTo(address);

        ProfileVisit retry = openProfile(session);
        mvc.perform(confirm(retry, email("retry"), "090-3333-4444", "", "", ""))
            .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM profile_change_draft WHERE session_hash = ? "
            + "AND expires_at <= clock_timestamp()", Integer.class, SessionIds.hash(session.getValue()))).isZero();
    }

    @Test
    @Tag("S-26-003/D-15001/3")
    @DisplayName("会員情報変更は予約時点の代表者連絡先を変更しない")
    void doesNotChangeReservationContactSnapshot() throws Exception {
        String address = email("snapshot");
        long memberId = register(address, PASSWORD);
        long tourId = jdbc.queryForObject("""
            INSERT INTO tour (tour_name, destination, days, tour_type, itinerary, inclusions, created_by, updated_by)
            VALUES ('京都', '京都府', 2, 'OVERNIGHT', '清水寺', '宿泊', 'test', 'test')
            RETURNING tour_id
            """, Long.class);
        long departureId = jdbc.queryForObject("""
            INSERT INTO departure (tour_id, departure_date, capacity, remaining_seats, adult_price, child_price,
                min_participants, created_by, updated_by)
            VALUES (?, '2027-04-01', 20, 20, 30000, 20000, 10, 'test', 'test')
            RETURNING departure_id
            """, Long.class, tourId);
        long reservationId = jdbc.queryForObject("""
            INSERT INTO reservation (reservation_no, member_id, departure_id, adult_count, child_count,
                infant_count, total_price, exclusive_price, tax_amount, tax_rate,
                contact_phone, contact_email, payment_method, created_by, updated_by)
            VALUES ('ABCDEFGH2345', ?, ?, 1, 0, 0, 30000, 30000, 0, 0, '0312345678', ?, 'CARD', 'test', 'test')
            RETURNING reservation_id
            """, Long.class, memberId, departureId, address);
        Cookie session = loginExistingMember(address);
        ProfileVisit input = openProfile(session);
        MvcResult confirmation = mvc.perform(confirm(input, email("snapshot-new"), "090-1111-2222",
                "", "", ""))
            .andExpect(status().isOk()).andReturn();

        assertThat(update(input, confirmation).getResponse().getStatus()).isEqualTo(302);
        assertThat(jdbc.queryForObject("SELECT contact_phone FROM reservation WHERE reservation_id = ?",
            String.class, reservationId)).isEqualTo("0312345678");
        assertThat(jdbc.queryForObject("SELECT contact_email FROM reservation WHERE reservation_id = ?",
            String.class, reservationId)).isEqualTo(address);
    }

    @Test
    @Tag("S-26-003/D-15001/4")
    @Tag("S-26-003/D-15003/1")
    @DisplayName("自身のメールの前後空白・ドメイン大小違いを許し、ローカル部の大小違いを区別する")
    void normalizesEmailUniquenessAsSpecified() throws Exception {
        String address = email("Local");
        Cookie session = loginMember(address);
        ProfileVisit input = openProfile(session);

        MvcResult sameAddress = mvc.perform(confirm(input, " " + address.replace("@example.com", "@EXAMPLE.COM") + " ",
                "090-1111-2222", "", "", "")).andExpect(status().isOk()).andReturn();
        assertThat(update(input, sameAddress).getResponse().getStatus()).isEqualTo(302);

        ProfileVisit next = openProfile(session);
        String localCaseEmail = address.replaceFirst("Local", "local");
        MvcResult localCase = mvc.perform(confirm(next, localCaseEmail, "090-1111-2222", "", "", ""))
            .andExpect(status().isOk()).andReturn();
        MvcResult result = update(next, localCase);

        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE member_id = ?",
            String.class, memberId(localCaseEmail))).isEqualTo(localCaseEmail);
    }

    @Test
    @Tag("S-26-003/D-15001/2")
    @DisplayName("更新要求の会員IDを差し替えても本人の会員以外は変更されない")
    void ignoresSubmittedMemberIdAndUpdatesOnlyAuthenticatedMember() throws Exception {
        String ownEmail = email("own");
        String victimEmail = email("victim");
        long victimId = register(victimEmail, PASSWORD);
        Cookie session = loginMember(ownEmail);
        ProfileVisit input = openProfile(session);

        MvcResult confirmation = mvc.perform(confirm(input, email("own-new"), "090-1111-2222",
                "", "", "").param("memberId", Long.toString(victimId)))
            .andExpect(status().isOk()).andReturn();
        assertThat(update(input, confirmation).getResponse().getStatus()).isEqualTo(302);

        assertThat(jdbc.queryForObject("SELECT email FROM member WHERE member_id = ?", String.class, victimId))
            .isEqualTo(victimEmail);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM member WHERE email = ?", Integer.class, ownEmail))
            .isZero();
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("未認証の会員情報変更画面へのアクセスはログインへ戻す")
    void requiresAnAuthenticatedMember() throws Exception {
        MvcResult result = mvc.perform(get("/members/profile")).andReturn();

        assertThat(result.getResponse().getStatus()).isEqualTo(302);
        assertThat(result.getResponse().getHeader("Location")).contains("/login?returnTo=");
    }
}

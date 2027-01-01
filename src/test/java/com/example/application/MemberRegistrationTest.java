package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.member.MemberRegistration;
import com.example.application.member.RegistrationResult;
import com.example.application.log.OperationLogWriteException;
import com.example.application.log.OperationLogger;
import com.example.application.outbound.OutboundRequests;
import com.example.application.outbound.OutboundPolicy;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.member.MemberStore;
import com.example.domain.member.NewMember;
import com.example.domain.member.RegistrationInput;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("会員登録の処理（S-22-001）")
class MemberRegistrationTest {

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final InMemoryOutboundStore outboundStore = new InMemoryOutboundStore();
    private final Set<String> emails = new HashSet<>();
    private final List<NewMember> created = new ArrayList<>();
    private final List<String> hashed = new ArrayList<>();
    private final List<String> auditLines = new ArrayList<>();
    private final MutableClock clock = new MutableClock(Instant.parse("2025-01-01T00:00:00Z"));
    private final OperationLogger operationLog = new OperationLogger(auditLines::add,
        new MutableClock(Instant.parse("2025-01-01T00:00:00Z")), () -> "correlation-1");

    private final MemberStore members = new MemberStore() {
        @Override
        public OptionalLong createIfEmailAbsent(NewMember member, String hash, String actor) {
            if (!emails.add(member.email())) {
                return OptionalLong.empty();
            }
            created.add(member);
            return OptionalLong.of(created.size());
        }

        @Override
        public OptionalLong findMemberIdByEmail(String email) {
            for (int i = 0; i < created.size(); i++) {
                if (created.get(i).email().equals(email)) {
                    return OptionalLong.of(i + 1);
                }
            }
            return OptionalLong.empty();
        }
    };
    private final PasswordHasher hasher = new PasswordHasher() {
        @Override
        public String hash(String raw) {
            hashed.add(raw);
            return "hash:" + raw.length();
        }

        @Override
        public boolean matches(String raw, String hash) {
            return false;
        }
    };
    private final OutboundRequests outbound = new OutboundRequests(outboundStore, List.of(), tx,
        clock, new OutboundPolicy(4, Duration.ofMinutes(30)),
        message -> { });
    private final MemberRegistration registration = new MemberRegistration(members, hasher, outbound, tx,
        operationLog);

    private static RegistrationInput input(String email, String passwordConfirm) {
        return new RegistrationInput("山田", "太郎", "ヤマダ", "タロウ", "1980-01-31", "MALE", "100-0001",
            "東京都千代田区千代田1-1", "03-1234-5678", email, "Passw0rd!", passwordConfirm, true, true);
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/1")
    @Tag("S-26-001/D-15001/8")
    void 登録すると会員と完了メールの送信要求が同じトランザクションで作られる() {
        var result = registration.register(input("taro@example.com", "Passw0rd!"));

        assertThat(result).isInstanceOf(RegistrationResult.Registered.class);
        assertThat(created).hasSize(1);
        assertThat(outboundStore.rows).hasSize(1);
        var row = outboundStore.rows.values().iterator().next();
        assertThat(row.refundId()).isNull();
        assertThat(row.paymentOrderNo()).isNull();
        assertThat(row.requestKey()).isEqualTo("member-registered:1");
        assertThat(row.payload()).contains("\"template\":\"M-00001\"", "\"to\":\"taro@example.com\"",
            "\"lastName\":\"山田\"", "\"firstName\":\"太郎\"", "\"email\":\"taro@example.com\"")
            .doesNotContain("Passw0rd!");
        assertThat(tx.committed).isPositive();
        assertThat(auditLines).singleElement().satisfies(line -> {
            assertThat(line).contains("action=MEMBER_REGISTER", "targetId=1", "beforeState=ABSENT",
                "afterState=ACTIVE", "result=SUCCESS", "correlationId=correlation-1");
            assertThat(line).doesNotContain("taro@example.com", "東京都", "03-1234-5678");
        });
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/9")
    @Tag("S-26-001/D-15001/11")
    void 登録済みのメールアドレスは会員を作らずお知らせを要求する() {
        outboundStore.clockNow = clock.instant();
        registration.register(input("taro@example.com", "Passw0rd!"));
        var again = registration.register(input("taro@example.com", "Passw0rd!"));

        assertThat(again).isInstanceOf(RegistrationResult.AlreadyRegistered.class);
        assertThat(created).hasSize(1);
        assertThat(outboundStore.rows).hasSize(2);
        assertThat(outboundStore.rows.values()).filteredOn(r -> r.payload().contains("M-00002"))
            .singleElement().satisfies(r -> {
                assertThat(r.requestKey()).startsWith("member-notice:1:").doesNotContain("taro@example.com");
                assertThat(r.payload()).contains("\"to\":\"taro@example.com\"").doesNotContain("Passw0rd!");
            });
        assertThat(hashed).hasSize(2);
        assertThat(auditLines).hasSize(2);
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/10")
    void 登録済みのお知らせは最後の要求から24時間後に再び作る() {
        outboundStore.clockNow = clock.instant();
        registration.register(input("limit@example.com", "Passw0rd!"));
        registration.register(input("limit@example.com", "Passw0rd!"));
        clock.advance(Duration.ofHours(24).minusSeconds(1));
        registration.register(input("limit@example.com", "Passw0rd!"));
        assertThat(outboundStore.rows).hasSize(2);
        clock.advance(Duration.ofSeconds(1));
        outboundStore.clockNow = clock.instant();
        registration.register(input("limit@example.com", "Passw0rd!"));
        assertThat(outboundStore.rows).hasSize(3);
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/3")
    void 入力の誤りは保存もハッシュ化もメール要求もしない() {
        var result = registration.register(input("taro@example.com", "Different1"));

        assertThat(result).isInstanceOf(RegistrationResult.Rejected.class);
        assertThat(created).isEmpty();
        assertThat(hashed).isEmpty();
        assertThat(outboundStore.rows).isEmpty();
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15003/1")
    void 前後空白とドメイン部の大小違いは同じアドレスとして重複する() {
        registration.register(input("taro@example.com", "Passw0rd!"));
        var again = registration.register(input(" taro@EXAMPLE.com ", "Passw0rd!"));
        var other = registration.register(input("Taro@example.com", "Passw0rd!"));

        assertThat(again).isInstanceOf(RegistrationResult.AlreadyRegistered.class);
        assertThat(other).isInstanceOf(RegistrationResult.Registered.class);
    }

    @Test
    @Tag("REQ-22001")
    void 操作ログの障害で会員登録結果を誤って失敗にしない() {
        OperationLogger unavailable = new OperationLogger(line -> {
            throw new OperationLogWriteException();
        }, new MutableClock(Instant.parse("2025-01-01T00:00:00Z")), () -> "correlation-1");
        MemberRegistration withUnavailableLog = new MemberRegistration(members, hasher, outbound, tx, unavailable);

        assertThat(withUnavailableLog.register(input("next@example.com", "Passw0rd!")))
            .isInstanceOf(RegistrationResult.Registered.class);
        assertThat(tx.committed).isPositive();
    }
}

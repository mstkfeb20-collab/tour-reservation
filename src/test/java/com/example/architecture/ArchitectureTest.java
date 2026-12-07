package com.example.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

/**
 * 設計の境界を機械的に守る（docs/architecture.md）。
 * 失敗メッセージには「理由・修正・参照」を含め、エージェントが自分で直せるようにする。
 */
@DisplayName("アーキテクチャの境界")
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.example");
    }

    @Test
    @DisplayName("ARCH-001 レイヤーの依存方向を守る")
    void layers() {
        layeredArchitecture()
            .consideringOnlyDependenciesInLayers()
            .withOptionalLayers(true)
            .layer("domain").definedBy("com.example.domain..")
            .layer("application").definedBy("com.example.application..")
            .layer("infrastructure").definedBy("com.example.infrastructure..")
            .whereLayer("application").mayOnlyBeAccessedByLayers("infrastructure")
            .whereLayer("infrastructure").mayNotBeAccessedByAnyLayer()
            .because("""

                理由: domain は他の層に依存してはいけません。依存方向が逆になると、業務ルールが技術の都合で変わります。
                修正: domain に interface を置き、実装を infrastructure に置いてください（依存性の逆転）。
                参照: docs/architecture.md#依存方向""")
            .check(classes);
    }

    @Test
    @DisplayName("ARCH-002 domain はフレームワークや入出力に依存しない")
    void domainIsPure() {
        noClasses().that().resideInAPackage("com.example.domain..")
            .should().dependOnClassesThat().resideInAnyPackage("java.sql..", "java.io..", "java.net..")
            .because("""

                理由: domain に入出力の都合が入ると、業務ルールをテストだけで確かめられなくなります。
                修正: 入出力は infrastructure に置き、domain には interface だけを置いてください。
                参照: docs/architecture.md#レイヤー""")
            .check(classes);
    }

    @Test
    @DisplayName("ARCH-003 domain・application は Spring・JPA に依存しない")
    void coreHasNoFramework() {
        noClasses().that().resideInAnyPackage("com.example.domain..", "com.example.application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..",
                "org.hibernate..")
            .because("""

                理由: 方式の部品（トランザクション境界・再試行など）は interface で受け、フレームワークなしでテストできる形にします。
                修正: Spring・JPA を使う実装は infrastructure に置き、FoundationConfig で組み立ててください。
                参照: docs/architecture.md#レイヤー""")
            .check(classes);
    }

    @Test
    @DisplayName("ARCH-004 外部への HTTP 呼出しは infrastructure.client に集める")
    void httpOnlyInClientPackage() {
        noClasses().that().resideOutsideOfPackage("com.example.infrastructure.client..")
            .should().dependOnClassesThat().resideInAnyPackage("java.net.http..", "org.springframework.web.client..",
                "org.springframework.web.reactive.function.client..")
            .because("""

                理由: 外への要求は送信要求に記録してコミット後に送ります（S-11-001/D-06001/3）。呼出しが散ると境界を守れません。
                修正: 呼出しは infrastructure.client に置き、OutboundSender として OutboundRequests から使ってください。
                参照: docs/tasks/S-11-001_方式設計書.md""")
            .check(classes);
    }

    @Test
    @DisplayName("ARCH-005 システム時刻を直接参照しない（Clock を受け取る）")
    void noDirectSystemTime() {
        noClasses().that().resideInAnyPackage("com.example.domain..", "com.example.application..")
            .should().callMethod(java.time.Instant.class, "now")
            .orShould().callMethod(java.time.LocalDate.class, "now")
            .orShould().callMethod(java.time.LocalDateTime.class, "now")
            .orShould().callMethod(java.time.ZonedDateTime.class, "now")
            .orShould().callMethod(System.class, "currentTimeMillis")
            .because("""

                理由: 時刻を直接取ると、期限・境界値のテストができず、日本時間の扱いもばらつきます（D-14005/1・D-14011）。
                修正: Clock を引数で受け取り、BusinessTime.today(clock) などを使ってください。
                参照: docs/tasks/S-11-001_方式設計書.md""")
            .check(classes);
    }

    @Test
    @Tag("S-13-001/D-10009/1")
    @DisplayName("ARCH-006 標準出力・標準エラーに出さない（共通ロガーを使う）")
    void noStandardStreams() {
        com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS
            .because("""

                理由: 標準出力への直接出力は、相関IDも個人情報のマスキングもなく、ログの保存・監視の対象になりません。
                修正: AppLogger（application.log）を使ってください。例外は printStackTrace ではなく共通ロガーに相関ID付きで記録します。
                参照: docs/tasks/S-13-001_メッセージ・ログ設計書.md（D-10009/1）""")
            .check(classes);
        com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS
            .check(classes);
    }
}

package bidvector.app.collection

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcRawObservationStore
import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.BidVectorApplication
import bidvector.app.PRODUCTION_DISPATCH_PROPERTIES
import bidvector.app.wiring.CollectionTerminationTestConfiguration
import bidvector.app.wiring.E2E_FIXED_NOW
import bidvector.app.wiring.FixedClockTestConfiguration
import bidvector.app.wiring.PersistenceWiring
import bidvector.app.wiring.RecordingCollectionTermination
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.NOTICE_NUMBER_RAW_KEY
import bidvector.procurement.NOTICE_ROUND_RAW_KEY
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.event.ApplicationPreparedEvent
import org.springframework.context.ApplicationListener
import org.springframework.context.ConfigurableApplicationContext
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import javax.sql.DataSource

private const val POSTGRES_IMAGE = "postgres:16.4"
private const val TEST_CREDENTIAL_VALUE = "requirement-e2e-test-fixture-credential"
private const val SERVICE_KEY = "REQUIREMENT-E2E-SENTINEL+KEY/value="
private const val REQUIREMENT_E2E_RELEASE_SHA = "requirement-e2e-release"
private val REQUIREMENT_E2E_SEED_RELEASE = ReleaseIdentifier("requirement-e2e")

/** 심는 공고의 마감 — 창(30일) **안**이다. 창 밖 공고는 후보가 아니다(그 축은 단위 test 의 것이다). */
private const val DEADLINE_IN_SECONDS = 3L * 86_400L

/** mock 이 한 공고에 내는 면허명 둘 — 저장된 행이 그 수와 같아야 한다. */
private val LICENSE_NAMES = listOf("토목공사업/2/1253", "건축공사업/2/1254")

/**
 * **출하 `mode=once` 러너가 적재와 건너뜀을 지나는가**(M17/17I 수정 라운드 3 · Codex r2 medium).
 *
 * 앞 라운드의 시험들은 각자 조각만 봤다 — 쓰기 경로 시험은 use case 를 직접 지어 `save` 가 아무것도
 * 하지 않는 저장소를 끼웠고, 전송 시험은 배선의 내부 팩토리만 불렀고, HTTP E2E 둘은 요건을 손으로
 * 심었다. 그래서 **출하 배선이 원문을 V13 에 적고 재실행에서 그 공고를 건너뛰는** 경로는 어느
 * 시험도 지나지 않았다.
 *
 * 여기서는 운영 인자(`bidvector.requirement-collection.mode=once` + 상한·창·쪽 크기·실행 상태)로
 * **실제 러너 빈**을 켜고, 합성 조달청 응답(loopback mock)과 **격리된 DB**(Testcontainers)를 붙인다.
 * 두 번째 run 의 「호출 0 회」는 mock 이 받은 요청 목록으로 선다 — 저장 행 수가 늘지 않는 것만으로는
 * 「적재를 건너뛴 것」과 「호출하고 버린 것」이 갈리지 않는다.
 */
class RequirementCollectionE2ETest {
    companion object {
        private val postgres: PostgreSQLContainer =
            PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE))
                .withDatabaseName("bidvector_requirement_e2e_test")
                .withUsername("bidvector_admin")
                .withPassword("bidvector_test_only")
                .also { it.start() }

        private val dataSource: DataSource =
            org.postgresql.ds.PGSimpleDataSource().apply {
                setUrl(postgres.jdbcUrl)
                user = postgres.username
                password = postgres.password
            }

        init {
            // **출하 마이그레이션 구성 그대로** — 심기가 기동보다 앞서므로 표가 먼저 있어야 한다
            // (test 가 자기 사본으로 Flyway 를 세우면 출하 쪽 변화가 여기 비친다).
            PersistenceWiring.ownerMigration(dataSource).migrate()
        }

        @AfterAll
        @JvmStatic
        fun stop() {
            postgres.stop()
        }
    }

    private val logs = ListAppender<ILoggingEvent>()

    private fun capturedLog(): String = logs.list.joinToString("\n") { it.formattedMessage }

    @Test
    fun `출하 러너가 면허 요건을 V13 에 적재하고 같은 공고를 다시 부르지 않는다`() {
        val nonce = newE2ENonce()
        val id = NoticeId(NoticeNumber.of("REQ-$nonce-001"), NoticeRound.of("000"))
        seedNotice(id)
        val runStateDir = Files.createTempDirectory("m17-requirement-run-state")

        MockRequirementKonepsHttp(LICENSE_NAMES).use { mock ->
            val first = boot(mock.baseUrl, runStateDir)

            first shouldContainExactly listOf(0)
            // 호출은 **그 공고 하나**다(후보가 하나이므로) — 수와 대상이 함께 선다.
            mock.requestedNotices shouldContainExactly listOf("${id.number.value}|${id.round.value}")
            headerRows(id) shouldBe 1
            storedStatus(id) shouldBe "COLLECTED"
            licenseRows(id) shouldBe LICENSE_NAMES.size
            // 저장된 면허명이 응답의 것이다 — 「행이 섰다」와 「그 행이 그 응답이다」는 다른 주장이다.
            storedLicenseNames(id) shouldBe LICENSE_NAMES.toSet()
            val finished = capturedLog()
            finished shouldContain "requirement-collection finished"
            finished shouldContain "candidates=1"
            finished shouldContain "fetched=1"
            finished shouldContain "collected=1"
            finished shouldContain "parsedRows=${LICENSE_NAMES.size}"
            finished shouldContain "unparsableRows=0"
            finished shouldContain "mismatched=0 halted=NONE"
            finished shouldContain "exit=0"
            finished shouldNotContain SERVICE_KEY

            // **같은 차수로 다시** — 이미 적힌 공고는 후보에서 걸러지므로 호출이 늘지 않는다.
            val second = boot(mock.baseUrl, runStateDir)

            second shouldContainExactly listOf(0)
            mock.requestedNotices.size shouldBe 1
            headerRows(id) shouldBe 1
            licenseRows(id) shouldBe LICENSE_NAMES.size
            val skipped = capturedLog()
            skipped shouldContain "candidates=1"
            skipped shouldContain "alreadyStored=1"
            skipped shouldContain "fetched=0"
            skipped shouldContain "exit=0"
        }
    }

    /** 후보가 되려면 공고 행이 있어야 한다 — 후보 질의는 마감 창만 본다(상태 조건이 없다). */
    private fun seedNotice(id: NoticeId) {
        val today = LocalDate.now()
        val policy = (KONEPS_COLLECTION_POLICY.resolve(today) as Resolution.Resolved).value
        val rawStore = JdbcRawObservationStore(dataSource, policy.fieldContracts, REQUIREMENT_E2E_SEED_RELEASE)
        val observation =
            RawNoticeObservation.of(
                mapOf(NOTICE_NUMBER_RAW_KEY to id.number.value, NOTICE_ROUND_RAW_KEY to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                Instant.now(),
            )
        JdbcNoticeRepository(dataSource).persist(
            NoticeCollected(
                id = id,
                businessCategory = null,
                baseAmount = null,
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = null,
                deadlineAt = Instant.now().plusSeconds(DEADLINE_IN_SECONDS),
                openingScheduledAt = null,
                raw = observation,
            ),
            rawStore.append(observation),
        )
    }

    private fun boot(
        baseUrl: String,
        runStateDir: Path,
    ): List<Int> {
        logs.list.clear()
        E2E_FIXED_NOW.set(null)
        var context: ConfigurableApplicationContext? = null
        try {
            context =
                SpringApplicationBuilder(
                    BidVectorApplication::class.java,
                    CollectionTerminationTestConfiguration::class.java,
                    FixedClockTestConfiguration::class.java,
                ).properties(
                    PRODUCTION_DISPATCH_PROPERTIES +
                        baseProperties() +
                        requirementProperties(baseUrl, runStateDir),
                ).listeners(ApplicationListener<ApplicationPreparedEvent> { attachRootLogCapture(logs) })
                    .run()
            return context.getBean(RecordingCollectionTermination::class.java).exitCodes.toList()
        } finally {
            context?.close()
        }
    }

    private fun baseProperties(): Map<String, String> =
        mapOf(
            "server.port" to "0",
            "spring.profiles.active" to "collection-e2e",
            "bidvector.persistence.jdbc-url" to postgres.jdbcUrl,
            "bidvector.persistence.username" to postgres.username,
            "bidvector.persistence.credential" to postgres.password,
            "operator.credential.value" to TEST_CREDENTIAL_VALUE,
            "bidvector.evaluation.candidate-cap" to "1000",
            "bidvector.release.sha" to REQUIREMENT_E2E_RELEASE_SHA,
        )

    /** 운영 래퍼가 주는 그 묶음이다 — 상한·창·쪽 크기·실행 상태에 기본값이 없다. */
    private fun requirementProperties(
        baseUrl: String,
        runStateDir: Path,
    ): Map<String, String> =
        mapOf(
            "bidvector.requirement-collection.mode" to "once",
            "bidvector.requirement-collection.calls-per-day" to "10",
            "bidvector.requirement-collection.calls-total" to "10",
            "bidvector.requirement-collection.deadline-window-days" to "30",
            "bidvector.requirement-collection.page-size" to "100",
            "bidvector.requirement-collection.run-state-dir" to runStateDir.toString(),
            "bidvector.koneps.service-key" to SERVICE_KEY,
            "bidvector.koneps.base-url" to baseUrl,
        )

    private fun headerRows(id: NoticeId): Int =
        queryOne(
            dataSource,
            "SELECT count(*) FROM notice_requirement WHERE notice_number = '${id.number.value}'",
        ) { it.getInt(1) }

    private fun storedStatus(id: NoticeId): String =
        queryOne(
            dataSource,
            "SELECT status FROM notice_requirement WHERE notice_number = '${id.number.value}'",
        ) { it.getString(1) }

    private fun licenseRows(id: NoticeId): Int =
        queryOne(
            dataSource,
            "SELECT count(*) FROM notice_requirement_row WHERE notice_number = '${id.number.value}'",
        ) { it.getInt(1) }

    private fun storedLicenseNames(id: NoticeId): Set<String> =
        queryOne(
            dataSource,
            "SELECT array_to_string(array_agg(name ORDER BY name), '|') FROM (" +
                "SELECT unnest(license_names) AS name FROM notice_requirement_row " +
                "WHERE notice_number = '${id.number.value}') AS names",
        ) { it.getString(1) }
            .orEmpty()
            .split('|')
            .filter { it.isNotBlank() }
            .toSet()
}

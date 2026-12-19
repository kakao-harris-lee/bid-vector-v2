package bidvector.app.collection

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcRawObservationStore
import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.TEST_NOTICE_URL_HOSTS
import bidvector.app.wiring.E2E_FIXED_NOW
import bidvector.app.wiring.PersistenceWiring
import bidvector.procurement.COLLECTION_BUDGET_ZONE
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
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.slf4j.LoggerFactory
import org.testcontainers.postgresql.PostgreSQLContainer
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.sql.DataSource

private const val TEST_CREDENTIAL_VALUE = "requirement-e2e-test-fixture-credential"
private const val SERVICE_KEY = "REQUIREMENT-E2E-SENTINEL+KEY/value="

/** 전송이 쓰는 꼴 — `URLEncoder` 로 **test 가 직접 짓는다**(배선의 값을 베끼면 등식이 공허해진다). */
private val ENCODED_SERVICE_KEY: String = URLEncoder.encode(SERVICE_KEY, StandardCharsets.UTF_8)
private const val REQUIREMENT_E2E_RELEASE_SHA = "requirement-e2e-release"
private val REQUIREMENT_E2E_SEED_RELEASE = ReleaseIdentifier("requirement-e2e")

/** 심는 공고의 마감 — 창(30일) **안**이다. 창 밖 공고는 후보가 아니다(그 축은 단위 test 의 것이다). */
private const val DEADLINE_IN_SECONDS = 3L * 86_400L

/** mock 이 한 공고에 내는 면허명 둘 — 저장된 행이 그 수와 같아야 한다. */
private val LICENSE_NAMES = listOf("토목공사업/2/1253", "건축공사업/2/1254")

/** 첫 test 의 응답 — 제한그룹 하나에 순번 둘(묶음이 사는지 보는 자리). */
private val LICENSE_NAME_ITEMS: (String, String) -> List<Map<String, String>> = { number, round ->
    LICENSE_NAMES.mapIndexed { index, name ->
        licenseLimitItem(number, round, "%06d".format(index + 1), groupNo = "1", licenseName = name)
    }
}

/** 주력분야 표본 — 12-18 실측이 본 꼴이다(`milestone-19.md` 「입력」 ①). 판정은 이 값을 읽지 않는다. */
private const val MAIN_FIELDS_SAMPLE = "[1^조경식재공사]"

/**
 * **12-18 표본이 보인 꼴 넷** — 공고 하나가 한 꼴이다(M19/19A). 공고번호의 꼬리가 꼴의 이름이고
 * mock 이 그것으로 응답을 고른다. 면허명은 이 파일이 이미 쓰는 이름이다(실 응답 본문은 싣지 않는다).
 */
private val REQUIREMENT_SHAPES: Map<String, (String, String) -> List<Map<String, String>>> =
    mapOf(
        // ① 제한 면허만 — 앞 판도 받던 꼴이다(통제군).
        "RESTRICTED" to { number: String, round: String ->
            listOf(licenseLimitItem(number, round, "000001", groupNo = "1", licenseName = LICENSE_NAMES[0]))
        },
        // ② 두 칸 공존 — 앞 판은 그 공고를 통째로 「수집 실패」로 적었다.
        "BOTHFIELD" to { number: String, round: String ->
            listOf(
                licenseLimitItem(
                    number,
                    round,
                    "000001",
                    groupNo = "1",
                    licenseName = LICENSE_NAMES[0],
                    permittedIndustries = "[토목시설물축조업]",
                ),
            )
        },
        // ③ 그룹 둘에 같은 순번 — 앞 판은 행 키에 그룹이 없어 같은 결말이었다.
        "SAMESERIAL" to { number: String, round: String ->
            listOf(
                licenseLimitItem(number, round, "000001", groupNo = "1", licenseName = LICENSE_NAMES[0]),
                licenseLimitItem(number, round, "000001", groupNo = "2", licenseName = LICENSE_NAMES[1]),
            )
        },
        // ④ 주력분야가 찬 항목 — 앞 판은 계약 밖 키라 읽지 않았다.
        "MAINFIELD" to { number: String, round: String ->
            listOf(
                licenseLimitItem(
                    number,
                    round,
                    "000001",
                    groupNo = "1",
                    licenseName = LICENSE_NAMES[0],
                    mainFields = MAIN_FIELDS_SAMPLE,
                ),
            )
        },
    )

/** 꼴마다 그 공고에 서야 하는 요건 행 수 — 합이 마침 줄의 `parsedRows` 다. */
private val EXPECTED_ROWS_BY_SHAPE = mapOf("RESTRICTED" to 1, "BOTHFIELD" to 2, "SAMESERIAL" to 2, "MAINFIELD" to 1)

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
 *
 * **차례를 선언한다**(M19/19A): 이 class 는 컨테이너 하나를 공유하므로 앞 test 가 심은 공고가 뒤
 * test 의 **후보 수**에 든다. 첫 test 는 `candidates=1` 을 단언하므로 그것이 먼저 돌아야 하고, 둘째
 * test 는 그 공고를 받아들이도록 후보 계수를 단언하지 않는다.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class RequirementCollectionE2ETest {
    companion object {
        private val postgres: PostgreSQLContainer = e2ePostgres("bidvector_requirement_e2e_test")

        private val dataSource: DataSource = e2eDataSource(postgres)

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

    private var lastStdio: String = ""

    private fun capturedLog(): String = logs.list.joinToString("\n") { it.formattedMessage }

    /**
     * **부재 단언의 대상**(D-6G-73 · 수정 라운드 5 · Codex r4 medium) — 로거 **메시지**에 예외 cause
     * 체인 전체와 표준 출력·오류를 더한다. 형제 갈래 셋이 이미 이 꼴이고 이 갈래만 메시지였다:
     * 서비스 키가 새는 가장 흔한 길은 정상 로그가 아니라 **실패 경로의 스택 트레이스**다(전송 예외의
     * 메시지에는 요청 URI 가 실리고 그 질의에 인코딩된 키가 있다).
     *
     * 이 대상이 메시지보다 **넓다는 대조**가 아래 「부재 단언의 대상은…」 test 다.
     */
    private fun capturedEverything(): String = capturedEverythingOf(logs, lastStdio)

    @Test
    @Order(1)
    fun `출하 러너가 면허 요건을 V13 에 적재하고 같은 공고를 다시 부르지 않는다`() {
        val nonce = newE2ENonce()
        val id = NoticeId(NoticeNumber.of("REQ-$nonce-001"), NoticeRound.of("000"))
        seedNotice(id)
        val runStateDir = Files.createTempDirectory("m17-requirement-run-state")

        MockRequirementKonepsHttp(LICENSE_NAME_ITEMS).use { mock ->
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
            // **원문과 URL 인코딩 양쪽**이 없어야 한다(수정 라운드 4 · Codex r3 medium) — 전송은
            // `serviceKey.urlEncoded` 를 쓰므로 원문만 보는 단언은 **실제로 실린 꼴**을 놓친다.
            // 합성 키의 `+`·`/`·`=` 가 인코딩에서 전부 바뀌어 원문 표식이 질의에 남지 않는다(실측).
            // 대상은 메시지가 아니라 **메시지 + 예외 cause 체인 + 표준 출력·오류**다(라운드 5).
            capturedEverything() shouldNotContain SERVICE_KEY
            capturedEverything() shouldNotContain ENCODED_SERVICE_KEY
            // 그 부재가 공허하지 않다는 증인 — 키는 **wire 에 실제로 실렸고** 그 꼴이 인코딩이다.
            mock.queries.isNotEmpty() shouldBe true
            mock.queries.all { it.contains("serviceKey=" + ENCODED_SERVICE_KEY) } shouldBe true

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

    /**
     * **12-18 표본의 꼴 넷을 한 run 에 먹인다**(M19/19A 완료 조건 3). 앞 판에서 ②③ 은 그 공고를
     * 「수집 실패」로 적었고(`unrepresentable`) ④ 의 값은 계약 밖 키라 읽히지 않았다.
     *
     * **계수 가운데 `candidates`·`alreadyStored` 는 단언하지 않는다** — 이 class 는 DB 하나를 공유하고
     * 앞 test 가 심은 공고가 후보 수에 든다. 재는 것은 **이 run 이 받은 것**이다: 네 공고를 다 적었고
     * (`collected=4`) 담지 못한 응답이 없다(`unrepresentable=0`). 행 수는 꼴마다 다르고 그 합이
     * `parsedRows` 다 — 한 꼴이 조용히 한 행으로 접히면 그 수가 먼저 붉는다.
     */
    @Test
    @Order(2)
    fun `12-18 표본의 꼴 넷이 모두 적힌다 — 표현 불가 0 · 주력분야는 열에만 남는다`() {
        val nonce = newE2ENonce()
        val ids = REQUIREMENT_SHAPES.keys.associateWith { shape -> seedShapeNotice(nonce, shape) }
        val runStateDir = Files.createTempDirectory("m19-requirement-shapes-run-state")

        MockRequirementKonepsHttp { number, round ->
            REQUIREMENT_SHAPES.getValue(number.substringAfterLast('-')).invoke(number, round)
        }.use { mock ->
            val exits = boot(mock.baseUrl, runStateDir)

            exits shouldContainExactly listOf(0)
            mock.requestedNotices.size shouldBe ids.size
            val finished = capturedLog()
            finished shouldContain "fetched=${ids.size}"
            finished shouldContain "collected=${ids.size}"
            finished shouldContain "parsedRows=${EXPECTED_ROWS_BY_SHAPE.values.sum()}"
            finished shouldContain "unparsableRows=0"
            finished shouldContain "unrepresentable=0"
            finished shouldContain "exit=0"
            ids.forEach { (shape, id) -> licenseRows(id) shouldBe EXPECTED_ROWS_BY_SHAPE.getValue(shape) }
            // **주력분야는 그 꼴의 공고에만, 받은 글자 그대로** — 다른 꼴의 행은 그 칸이 비어 있다.
            storedMainFields(ids.getValue("MAINFIELD")) shouldContainExactly listOf(MAIN_FIELDS_SAMPLE)
            storedMainFields(ids.getValue("BOTHFIELD")) shouldContainExactly listOf(null, null)
            // **「열에만」의 뒷쪽**(수정 라운드 1 · vr L-2) — 그 글자가 출력에는 없다. 앞 두 줄이
            // 비공허 증인이다: 같은 글자가 wire 로 와서 열에 닿았는데도 로그 메시지·예외 cause
            // 체인·표준 출력 어디에도 없다(대상은 서비스 키 부재 단언과 같은 넓은 축이다).
            capturedEverything() shouldNotContain MAIN_FIELDS_SAMPLE
        }
    }

    /**
     * **부재 단언의 대상이 메시지보다 넓다는 대조**(수정 라운드 5 · Codex r4 medium). 앞 판의 단언은
     * `formattedMessage` 하나였다 — 그 축에서는 인코딩된 키를 담은 요청 URI 가 **예외 원인**이나
     * 표준 오류로만 나간 누출이 통과한다(Codex 가 그 꼴로 실측했다).
     *
     * 재는 것은 거동이 아니라 **판독기**다: 표식을 예외 cause 체인과 표준 오류에만 심고, 좁은 축에서는
     * 보이지 않고 넓은 축에서는 보이는 것을 함께 단언한다. 즉 「누출이 그 꼴로 생기면 위 test 의 부재
     * 단언이 붉는다」가 이 test 의 주장이다(심는 자리가 test 이므로 출하 거동을 주장하지 않는다).
     */
    @Test
    @Order(3)
    fun `부재 단언의 대상은 예외 cause 체인과 표준 오류까지다 — 메시지만 보면 놓친다`() {
        attachRootLogCapture(logs)
        logs.list.clear()
        lastStdio = ""
        val causeMarker = "req-e2e-leak-probe-in-cause"
        val stdioMarker = "req-e2e-leak-probe-in-stdio"

        capturingStdio({ lastStdio = it }) {
            // 실패 경로의 꼴 — 전송 예외의 **원인** 메시지에 요청 URI 가 실린다(그 질의에 키가 있다).
            LoggerFactory.getLogger(javaClass).error(
                "requirement-collection transport failed",
                IllegalStateException("wrapped", IllegalStateException("GET /mock/list?serviceKey=$causeMarker")),
            )
            // Boot 의 실패 보고는 로거가 아니라 이 채널로 나간다.
            System.err.println("boot failure report: serviceKey=$stdioMarker")
        }

        // 좁은 축(메시지)은 둘 다 **보지 못한다** — 앞 판의 부재 단언이 이 축이었다.
        capturedLog() shouldNotContain causeMarker
        capturedLog() shouldNotContain stdioMarker
        // 넓은 축은 둘 다 본다 — 위 test 의 부재 단언이 이 축이다.
        capturedEverything() shouldContain causeMarker
        capturedEverything() shouldContain stdioMarker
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
        JdbcNoticeRepository(dataSource, TEST_NOTICE_URL_HOSTS).persist(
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
        // 표준 출력·오류도 **이 실행 동안** 잡는다 — 부재 단언이 그 채널까지 본다(공용 자리의 KDoc 에
        // 기동을 블록 안에 두는 사유가 있다).
        return capturingStdio({ lastStdio = it }) {
            bootCollectionOnce(logs, baseProperties() + requirementProperties(baseUrl, runStateDir))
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
            // 래퍼가 하는 일과 **같은 규칙**으로 짓는다(`date +%Y-%m`, KST) — 이 값은 단언이 아니라
            // 입력이다. 기동 대조는 붙은 달과 기동 날짜의 달이 같을 때 선다.
            "bidvector.requirement-collection.accounting-period" to
                YearMonth.now(COLLECTION_BUDGET_ZONE).toString(),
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

    /** 꼴 하나를 지목하는 공고 — 꼬리가 꼴의 이름이고 mock 이 그것으로 응답을 고른다. */
    private fun seedShapeNotice(
        nonce: String,
        shape: String,
    ): NoticeId {
        val id = NoticeId(NoticeNumber.of("REQ-$nonce-$shape"), NoticeRound.of("000"))
        seedNotice(id)
        return id
    }

    /**
     * 저장된 주력분야를 **열에서 직접** 읽는다(자리 번호 차례) — 읽기 경로는 그 값을 돌려주지 않으므로
     * (M19/19A D-5) 이것이 「wire 의 글자가 그 칸에 닿았다」의 유일한 증인이다.
     */
    private fun mainFieldsSql(id: NoticeId): String =
        "SELECT main_fields FROM notice_requirement_row " +
            "WHERE notice_number = '${id.number.value}' ORDER BY row_ordinal"

    private fun storedMainFields(id: NoticeId): List<String?> =
        dataSource.connection.use { connection ->
            connection.createStatement().use { statement ->
                // `generateSequence` 를 쓰지 않는다 — `NULL` 칸이 `null` 로 와서 수열을 **끝낸다**
                // (빈 칸이 두 개인 꼴이 조용히 「행 0」으로 읽힌다).
                statement.executeQuery(mainFieldsSql(id)).use { rows ->
                    buildList { while (rows.next()) add(rows.getString(1)) }
                }
            }
        }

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

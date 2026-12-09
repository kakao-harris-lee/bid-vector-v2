package bidvector.app.http

import bidvector.adapters.persistence.JdbcNoticeRepository
import bidvector.adapters.persistence.JdbcRawObservationStore
import bidvector.adapters.persistence.ReleaseIdentifier
import bidvector.app.BidVectorApplication
import bidvector.app.PRODUCTION_DISPATCH_PROPERTIES
import bidvector.app.TEST_NOTICE_URL_HOSTS
import bidvector.app.adminDataSource
import bidvector.procurement.Agency
import bidvector.procurement.AgencyName
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.NoticeCollected
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticeTitle
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.ResolvedBaseAmount
import bidvector.procurement.SourceEndpoint
import bidvector.qualification.LicenseVerdict
import bidvector.sharedkernel.Currency
import bidvector.sharedkernel.FloorRate
import bidvector.sharedkernel.FloorRateOrigin
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Provenance
import bidvector.sharedkernel.Rate
import bidvector.sharedkernel.Resolution
import bidvector.sharedkernel.VatTreatment
import bidvector.workflow.evaluation.NoticeByIdPort
import bidvector.workflow.evaluation.OperatorProfilePort
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.resttestclient.TestRestTemplate
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.http.HttpEntity
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.ResponseEntity
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import javax.sql.DataSource
import kotlin.reflect.full.memberProperties

/** M9/OPS-10 — 이 조립이 쓰는 행에 찍히는 릴리스 라벨(test 고정값) — 속성과 저장소가 같은 값을 쓴다. */
private const val TEST_RELEASE_LABEL = "bid-price-request-e2e-release"

private val TEST_RELEASE_ID = ReleaseIdentifier(TEST_RELEASE_LABEL)

/**
 * 투찰가 요청의 **출하 조립 E2E**(M7/7C ②) — production 조립을 실제로 부팅해(`EvaluationDryRunE2ETest`
 * 와 같은 기법) 실 PostgreSQL 에 공고·전략을 심고 endpoint 를 왕복한다.
 *
 * 이 자리에서만 재는 것 셋:
 * 1. **출하 배선이 실제로 선다** — 새 포트 둘(공고 단건 읽기·자격 판정 봉투)과 요청 스코프
 *    팩토리가 production 컨텍스트에서 조립된다. 이중체 위의 test 는 이것을 재지 못한다.
 * 2. **privacy 음성 대조** — 공고명·기관명이 **DB 에 있는데도** 응답 본문에 나타나지 않는다.
 *    원문이 없는 표본으로는 「안 실린다」가 공허하게 참이다.
 * 3. **외부 effect 0** — outbox 행이 늘지 않는다(알림함 기록은 7C ③ 뒤, 지금은 요청까지다).
 */
class BidPriceRequestE2ETest {
    companion object {
        private const val TEST_CREDENTIAL_VALUE = "bid-price-e2e-test-fixture-credential"
        private const val CANDIDATE_CAP = 100

        private val fixture =
            ProductionApplicationTestSupport(
                databaseName = "bidvector_bid_price_e2e_test",
                credentialValue = TEST_CREDENTIAL_VALUE,
                releaseLabel = TEST_RELEASE_LABEL,
                candidateCap = CANDIDATE_CAP.toString(),
            )

        private val postgres = fixture.postgres
        private lateinit var context: ConfigurableApplicationContext
        private var port: Int = 0

        @JvmStatic
        @BeforeAll
        fun boot() {
            context =
                fixture.boot(
                    builder =
                        SpringApplicationBuilder(BidVectorApplication::class.java)
                            .properties(PRODUCTION_DISPATCH_PROPERTIES),
                )
            port = fixture.port
        }

        @JvmStatic
        @AfterAll
        fun shutdown() = fixture.shutdown()
    }

    private val restTemplate: TestRestTemplate = TestRestTemplate()

    private fun url(path: String): String = "http://localhost:$port$path"

    private fun dataSource(): DataSource = context.getBean(DataSource::class.java)

    @BeforeEach
    fun resetTables() {
        adminDataSource(postgres).connection.use { connection ->
            connection.createStatement().use {
                it.execute(
                    "TRUNCATE TABLE notice, notice_audit, rejected_write, raw_observation, " +
                        "provenance_authority, operator_strategy, operator_strategy_revision, " +
                        "outbox, api_request_audit, browser_session, account RESTART IDENTITY CASCADE",
                )
            }
        }
        session =
            ProductionSessionSupport(restTemplate, ::url)
                .seedAndSignIn(adminDataSource(postgres), "bid-price-e2e-owner")
    }

    /**
     * **M15/15A — 이 경로들은 세션으로만 닿는다.** V28 이 전략을 계정 소유로 옮기면서 자격 헤더
     * 경로(계정이 없다)는 401 이다. 매 test 앞에서 계정을 새로 심고 로그인한다 — 표 비우기가
     * `account` 까지 지우므로 세션도 함께 사라진다.
     */
    private lateinit var session: ProductionSessionSupport

    private fun authorizedHeaders(): HttpHeaders = session.writeHeaders()

    private fun post(
        number: String,
        round: String = "000",
        currentActiveBids: Int = 0,
        headers: HttpHeaders = authorizedHeaders(),
    ): ResponseEntity<Map<String, Any?>> {
        @Suppress("UNCHECKED_CAST")
        return restTemplate.exchange(
            url("/api/bid-price-requests"),
            HttpMethod.POST,
            HttpEntity(
                mapOf(
                    "requestKey" to nextEvaluationRequestKey(),
                    "noticeNumber" to number,
                    "noticeRound" to round,
                    "currentActiveBids" to currentActiveBids,
                ),
                headers,
            ),
            Map::class.java,
        ) as ResponseEntity<Map<String, Any?>>
    }

    /** DB 직접 설정 — 전략 편집 HTTP 경로로 `max_active_bids` 를 넣을 수 없다(알려진 제한, D-6A3-4). */
    private fun insertStrategy(maxActiveBids: Int) {
        dataSource().connection.use { connection ->
            connection
                .prepareStatement(
                    "INSERT INTO operator_strategy (account_id, revision, focus_categories, focus_region_terms, " +
                        "exclude_region_terms, required_keyword_terms, exclude_keyword_terms, " +
                        "bid_now_threshold, review_threshold, max_active_bids) " +
                        "VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?, ?)",
                ).use { statement ->
                    val empty = connection.createArrayOf("text", emptyArray<String>())
                    statement.setLong(1, session.accountId)
                    statement.setArray(2, empty)
                    statement.setArray(3, empty)
                    statement.setArray(4, empty)
                    statement.setArray(5, empty)
                    statement.setArray(6, connection.createArrayOf("text", arrayOf("이-문구는-공고에-없다")))
                    statement.setBigDecimal(7, BigDecimal("0.80"))
                    statement.setBigDecimal(8, BigDecimal("0.50"))
                    statement.setInt(9, maxActiveBids)
                    statement.executeUpdate()
                }
        }
    }

    private fun outboxRowCount(): Int =
        dataSource().connection.use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT COUNT(*) FROM outbox").use { rs ->
                    rs.next()
                    rs.getInt(1)
                }
            }
        }

    /** 공고명·기관명·기초금액·게시 하한율을 **채운** 공고를 심는다(privacy 음성 대조의 전제). */
    private fun insertNotice(
        number: String,
        title: String,
        agencyName: String,
    ): NoticeId {
        val resolution = KONEPS_COLLECTION_POLICY.resolve(LocalDate.now())
        val fieldContracts = (resolution as Resolution.Resolved).value.fieldContracts
        val id = NoticeId(NoticeNumber.of(number), NoticeRound.of("000"))
        val observation =
            RawNoticeObservation.of(
                mapOf(RawKey("bidNtceNo") to id.number.value, RawKey("bidNtceOrd") to id.round.value),
                SourceEndpoint.NOTICE_LIST,
                Instant.now(),
            )
        val key = JdbcRawObservationStore(dataSource(), fieldContracts, TEST_RELEASE_ID).append(observation)
        val agency = Agency(code = null, name = requireNotNull(AgencyName.of(agencyName)))
        val command =
            NoticeCollected(
                id = id,
                businessCategory = null,
                baseAmount =
                    ResolvedBaseAmount.Direct.of(
                        2_000_000L,
                        Currency.KRW,
                        VatTreatment.INCLUSIVE,
                        Provenance.Published(id.round),
                    ),
                estimatedAmount = null,
                allocatedBudget = null,
                floorRate = FloorRate(Rate.ofFraction(BigDecimal("0.87745")), FloorRateOrigin.NoticeValue(id.round)),
                deadlineAt = Instant.now().plusSeconds(86_400),
                openingScheduledAt = null,
                raw = observation,
                title = NoticeTitle.of(title),
                demandAgency = agency,
                noticeAgency = agency,
            )
        JdbcNoticeRepository(dataSource(), TEST_NOTICE_URL_HOSTS).persist(command, key).write shouldBe
            PersistOutcome.Inserted
        return id
    }

    /**
     * **M17/17I — 단건 평가 쪽 포트도 기록 전용이다**(vr r1 F-2 의 처방 · 제안 목록 쪽은
     * `SuggestionProductionE2ETest` 의 같은 판정).
     *
     * 이 경로는 `LicenseJudgementPort` 를 지난다 — 제안 목록의 `LicenseGatePort` 와 **다른 빈**이고
     * shadow 감싸기도 따로다. 요건 표를 두 상태로 채워도 **응답의 자격 축 칸 전부**가 빈 표일 때와
     * 같은지 보고, 비공허 증인으로 같은 DB·같은 정책의 **감싸지 않은 판정**을 짓는다.
     *
     * 본문 전체가 아니라 자격 축으로 범위를 좁히는 이유는 `correlationId`·알림함 기록 상태가 호출
     * 순서에 따라 달라지기 때문이다. 좁힌 칸 집합이 비어 버리지 않게 **응답이 그 축의 칸 전부를
     * 싣는다**는 것을 `QualificationFields` 의 프로퍼티 이름 집합으로 함께 단언한다.
     */
    @Test
    fun `요건 표가 어떻게 차 있어도 단건 평가의 자격 축이 빈 표일 때와 같다`() {
        insertStrategy(maxActiveBids = 10)
        val notice = insertNotice("E2E-BP-1", title = "도로 포장 공사", agencyName = "서울특별시")
        declareHeldLicenses(dataSource(), session.accountId, HELD_LICENSE)
        val axisKeys = QualificationFields::class.memberProperties.map { it.name }.toSet()
        val baseline = qualificationAxis(axisKeys)
        baseline.keys shouldBe axisKeys
        baseline["licenseVerdict"] shouldBe "UNCERTAIN"
        baseline["licenseUncertainReason"] shouldBe "REQUIREMENT_DATA_ABSENT"

        assertFilledTableKeepsOutput(
            baseline = baseline,
            fill = { required -> storeRequirement(dataSource(), notice, required) },
            unwrappedVerdict = { unwrappedVerdictOf(notice) },
            observe = { qualificationAxis(axisKeys) },
        )
    }

    /** 응답의 자격 축 칸만 — 호출마다 달라지는 칸(`correlationId`·알림함 기록 상태)을 빼고 본다. */
    private fun qualificationAxis(axisKeys: Set<String>): Map<String, Any?> {
        val body = post("E2E-BP-1").body ?: error("본문이 비었다")
        return body.filterKeys { it in axisKeys }
    }

    /** **감싸지 않은** 판정 — 이 값이 기준선과 다를 때만 위 등식이 주장이 된다. */
    private fun unwrappedVerdictOf(id: NoticeId): LicenseVerdict =
        unwrappedJudgement(
            dataSource(),
            context.getBean(OperatorProfilePort::class.java),
            session.accountId,
            // 17D 가 이 포트를 **판 번호 봉투**로 넓혔다(`NoticeEdition`) — 판정은 판 번호를 쓰지
            // 않으므로 그 자리에서 공고만 꺼낸다(두 번째 조회로 집지 않는다 — 그 사이의 개정이
            // 평가가 본 판과 갈린다).
            requireNotNull(context.getBean(NoticeByIdPort::class.java).find(id)) { "공고를 읽지 못했다" }.notice,
        ).verdict

    @Test
    fun `출하 조립에서 공고 단건 평가가 근거를 낸다`() {
        insertStrategy(maxActiveBids = 10)
        insertNotice("E2E-BP-1", title = "도로 포장 공사", agencyName = "서울특별시")

        val response = post("E2E-BP-1")

        response.statusCode.value() shouldBe 200
        val body = response.body ?: error("본문이 비었다")
        body["noticeNumber"] shouldBe "E2E-BP-1"
        body["maxActiveBids"] shouldBe 10
        body["correlationId"].shouldNotBeNull()
        // 기초금액은 값과 basis·과세·provenance·해석 갈래를 함께 낸다(DEC-01).
        body["baseAmountWon"] shouldBe 2_000_000
        body["baseAmountBasis"] shouldBe "BASE_AMOUNT"
        body["baseAmountResolution"] shouldBe "DIRECT"
        // 게시 하한율이 근거로 선다(DEC-03) — 법정 하한율은 해석하지 않는다.
        body["publishedFloorRateFraction"] shouldBe "0.87745"
        body["floorRateGroundsState"] shouldBe "USABLE"
        // 자격 축은 프로필 미설정이라 판정 불가다 — 미달이 아니다(U-5).
        body["licenseVerdict"] shouldBe "UNCERTAIN"
        body["licenseValidity"] shouldBe "NOT_VERIFIED"
        // 출하 ML 은 항상 미가용이라 사다리가 「추천 없음」으로 내려온다.
        body["mlAnalysisState"] shouldBe "UNAVAILABLE"
        body["confidenceState"] shouldBe "NOT_AVAILABLE"
        // 가격 세 축은 상태와 사유만 낸다.
        body["bidPriceMenuState"] shouldBe "NOT_COMPUTED"
        body["floorShortfallState"] shouldBe "NOT_COMPUTED"
        // **M15/15A — 이 경로는 계정 전용이 됐다.** 세션 주체에는 계정이 있으므로 알림함에 적힌다.
        // 앞 판의 「적지 않음 + `NO_ACCOUNT_SUBJECT`」(M7/7C③-b)는 자격 헤더 주체의 갈래였고, 그
        // 주체는 이제 이 경로에 401 이다 — 갈래가 사라진 것이 아니라 입구가 닫혔다.
        body["inboxRecordState"] shouldBe "RECORDED_NEW"
        body["inboxRecordNotRecordedReason"] shouldBe null
    }

    /**
     * **privacy 음성 대조**(R-1 관례) — 공고명·기관명이 DB 에 있는데도 응답 어디에도 나타나지
     * 않는다. 「근거 원문」은 (출처 필드 + 요건 면허명 + 정책 version)이고 원시 관측 blob 이 아니다.
     */
    @Test
    fun `공고명과 기관명이 DB 에 있어도 응답에 실리지 않는다`() {
        insertStrategy(maxActiveBids = 10)
        insertNotice("E2E-BP-2", title = "비밀스러운공고명", agencyName = "비밀스러운기관명")

        val rendered = post("E2E-BP-2").body.toString()

        rendered shouldNotContain "비밀스러운공고명"
        rendered shouldNotContain "비밀스러운기관명"
    }

    @Test
    fun `외부 effect 가 없다 — outbox 행이 늘지 않는다`() {
        insertStrategy(maxActiveBids = 10)
        insertNotice("E2E-BP-3", title = "도로 포장 공사", agencyName = "서울특별시")

        post("E2E-BP-3").statusCode.value() shouldBe 200

        outboxRowCount() shouldBe 0
    }

    @Test
    fun `없는 공고는 404 NOTICE_NOT_FOUND 다`() {
        insertStrategy(maxActiveBids = 10)

        val response = post("E2E-BP-ABSENT")

        response.statusCode.value() shouldBe 404
        response.body?.get("code") shouldBe ErrorCode.NOTICE_NOT_FOUND
    }
}

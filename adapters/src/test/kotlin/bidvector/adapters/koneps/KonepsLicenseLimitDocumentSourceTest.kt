package bidvector.adapters.koneps

import bidvector.procurement.CollectionDropReason
import bidvector.procurement.ContractViolationAxis
import bidvector.procurement.IndustryRestrictionAxis
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceBatch
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.TruncationCause
import bidvector.procurement.decideQualificationFetch
import bidvector.sharedkernel.NoticeRound
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

private val FIXED_CLOCK: Clock = Clock.fixed(Instant.parse("2026-09-08T00:00:00Z"), ZoneOffset.UTC)
private val NOTICE_ID = NoticeId(NoticeNumber.of("SYN-LIC-0001"), NoticeRound.of("000"))

private fun newSource(
    server: MockKonepsServer,
    policy: KonepsHttpPolicyData = testKonepsHttpPolicy(),
): KonepsLicenseLimitDocumentSource =
    KonepsLicenseLimitDocumentSource(
        baseUri = server.baseUri,
        config =
            KonepsSourceConfig(
                gate = testCallGate(),
                serviceKey = ServiceKey.of("test-service-key"),
                httpPolicy = policy,
                collectionPolicyProvider = ::resolvedCollectionPolicy,
                clock = FIXED_CLOCK,
            ),
    )

private fun fetchEvidence(): QualificationFetchDecision.Fetch {
    val decision = decideQualificationFetch(NOTICE_ID, IndustryRestrictionAxis.Restricted)
    check(decision is QualificationFetchDecision.Fetch) { "술어가 Fetch 를 내지 않았다: $decision" }
    return decision
}

/** ③④, D-3B2-5 (a), D-3B2-6 (a) — `DocumentSourcePort` 구현(license-limit). */
class KonepsLicenseLimitDocumentSourceTest {
    @Test
    fun `업종제한이 있으면 정확히 1회 조회하고 LICENSE_LIMIT_DETAIL 로 낸다`() {
        val body =
            KonepsEnvelopeFixtures.success(
                listOf(
                    mapOf(
                        "bidNtceNo" to NOTICE_ID.number.value,
                        "bidNtceOrd" to "000",
                        "lcnsLmtNm" to "SYN-001/전기공사업",
                        "permsnIndstrytyList" to "[SYN-업종/0001]",
                    ),
                ),
                totalCount = 1,
                pageNo = 1,
                numOfRows = 100,
            )
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.size shouldBe 1
            batch.items.single().sourceEndpoint shouldBe SourceEndpoint.LICENSE_LIMIT_DETAIL
            server.requestCount shouldBe 1
        }
    }

    @Test
    fun `미등재 응답 키(zzNotAKonepsKey)는 COL-07 대로 unknownFields 로 계수된다 — 전체 원문 보존(masking 없음)`() {
        val body =
            KonepsEnvelopeFixtures.success(
                listOf(
                    mapOf(
                        "bidNtceNo" to NOTICE_ID.number.value,
                        "bidNtceOrd" to "000",
                        "zzNotAKonepsKey" to "SYN-상류-어휘-밖",
                    ),
                ),
                totalCount = 1,
                pageNo = 1,
                numOfRows = 100,
            )
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.accounting.unknownFields shouldBe 1
        }
    }

    @Test
    fun `제한 없음(resultCode 00 + totalCount 0)은 성공 + 빈 항목이다 — COL-04 첫째 acceptance`() {
        val body = KonepsEnvelopeFixtures.success(emptyList(), totalCount = 0, pageNo = 1, numOfRows = 100)
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.shouldBeEmpty()
            batch.accounting.sourceTotal shouldBe 0
            batch.accounting.truncated shouldBe false
        }
    }

    /**
     * **데이터 없음도 총수를 말한다**(수정 라운드 3 · Codex r2 high 의 짝). 요건 완결 술어가 「원천이
     * 말한 총수 == 받은 수」를 요구하므로, 문서화된 `03` 이 총수를 **남기지 않으면** 그 공고가 매 run
     * 재조회 대상이 된다. 어댑터가 그 자리에서 `0` 을 적는다는 사실을 여기서 잠근다.
     */
    @Test
    fun `resultCode 03 은 데이터 없음이다 — 총수 0 을 남긴다`() {
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, KonepsEnvelopeFixtures.NO_DATA))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.shouldBeEmpty()
            batch.accounting.sourceTotal shouldBe 0
            batch.accounting.truncated shouldBe false
        }
    }

    /**
     * **요건 내용 칸이 구조로 오면 그 행을 적지 않는다**(수정 라운드 3 · Codex r2 medium). 공통 원문
     * 매퍼는 객체·배열을 **직렬화한 텍스트**로 옮기고(그 규칙 자체는 맞다 — 개찰 축의 객체 칸들이
     * 그것에 기대 있다), 이 오퍼레이션에서는 그 텍스트가 그대로 **면허 이름**이 된다. 그러면
     * `{"name":…}` 이 대응 성공 행으로 세어지고 shadow 판정의 비교 키가 된다.
     *
     * 응답 본문을 **손으로** 짓는 이유는 fixture 의 항목 값이 문자열·`null` 뿐이기 때문이다(그 꼴로는
     * 이 축을 지을 수 없다).
     */
    @Test
    fun `면허명 칸이 JSON 객체면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchWithLicenseNameValue("""{"name":"토목공사업"}""")

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
        batch.accounting.dropReasons shouldBe
            mapOf(CollectionDropReason.CollectionContractViolation(ContractViolationAxis.SCALE) to 1)
    }

    /** 통제군 — **같은 본문에서 그 칸만** 문자열이면 행이 산다(위 단언이 「객체 때문」이라는 증거). */
    @Test
    fun `같은 본문에서 면허명이 문자열이면 그 행은 산다`() {
        val batch = fetchWithLicenseNameValue(""""토목공사업"""")

        batch.items.size shouldBe 1
        batch.accounting.dropped shouldBe 0
    }

    @Test
    fun `면허명 칸이 JSON 불리언이면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchWithLicenseNameValue("false")

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
    }

    /**
     * **숫자도 이름이 아니다**(수정 라운드 4 · Codex r3 medium). 앞 판은 객체·배열만 떨어뜨려
     * `-1.5` 가 `LicenseName("-1.5")` 로 섰고 그 비교 키는 `15` 였다 — P-17 이 **이름으로** 등재한
     * 칸의 타입이 바뀐 것을 「대응 성공」으로 집계하는 자리다.
     */
    @Test
    fun `면허명 칸이 JSON 숫자면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchWithLicenseNameValue("-1.5")

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
    }

    /** `null` 은 타입 위반이 아니라 **부재**다 — 두 칸이 다 없으면 행 단위 `Unparsable` 로 간다. */
    @Test
    fun `면허명 칸이 JSON null 이면 떨어뜨리지 않고 부재로 둔다`() {
        val batch = fetchWithLicenseNameValue("null")

        batch.items.size shouldBe 1
        batch.accounting.dropped shouldBe 0
    }

    /**
     * **식별자 칸도 같은 소진을 받는다**(수정 라운드 5 · Codex r4 high). 요건 **내용** 칸만 타입을
     * 보던 앞 판에서 `lmtGrpNo` 가 불리언·객체로 오면 그 텍스트(`false`·`{}`)가 그대로 **그룹 이름**이
     * 됐다. 그룹은 커널에서 **OR** 이므로 가짜 그룹 하나가 분기를 하나 더 열고, 그 분기의 요구를
     * 보유하면 다른 그룹의 요구를 못 채워도 `Eligible` 이 선다(가짜 충족 — 가장 비싼 방향).
     * 그 크기는 `RawRequirementConversionTest` 의 「가짜 그룹 이름이…」 가 값으로 적는다.
     */
    @Test
    fun `제한그룹번호가 JSON 불리언이면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchRawRows(rawRowJson(groupNoJson = "false"))

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
        batch.accounting.dropReasons shouldBe
            mapOf(CollectionDropReason.CollectionContractViolation(ContractViolationAxis.SCALE) to 1)
    }

    @Test
    fun `제한그룹번호가 JSON 객체면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchRawRows(rawRowJson(groupNoJson = """{"no":1}"""))

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
    }

    /** 순번은 **행을 가리키는 이름**이다 — 구조화 값이 그 자리에 오면 행 키가 지어진 값이 된다. */
    @Test
    fun `제한순번이 JSON 객체면 그 행은 계약 위반으로 떨어진다`() {
        val batch = fetchRawRows(rawRowJson(serialNoJson = "{}"))

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
    }

    /**
     * **통제군** — 식별자의 `null` 은 위반이 아니라 부재다(G-1 이 그 꼴을 `rowIdentifierIndeterminate`
     * 로 센다). 이 단언이 없으면 「식별자를 늘 요구한다」도 위 셋을 통과하고, 그러면 그룹 없는 단일
     * 그룹 공고가 통째로 수집 실패가 된다.
     */
    @Test
    fun `제한그룹번호가 JSON null 이면 떨어뜨리지 않고 부재로 둔다`() {
        val batch = fetchRawRows(rawRowJson(groupNoJson = "null"))

        batch.items.size shouldBe 1
        batch.accounting.dropped shouldBe 0
    }

    /**
     * 섞인 복수 행 — **그 행만** 떨어지고, 잃은 행이 있는 배치는 요건 결말에서 **수집 실패**다
     * (`KonepsRequirementSourceTest` 의 「일부 행만 탈락한 배치도 완결이 아니다」가 그 둘째 걸음이다).
     * 그래서 남은 한 행으로 충족을 말하는 자리가 없다.
     */
    @Test
    fun `잘못된 식별자가 섞인 복수 행은 그 행만 떨어진다`() {
        val batch =
            fetchRawRows(
                rawRowJson(groupNoJson = "false", serialNoJson = """"000001"""", licenseNameJson = """"토목공사업""""),
                rawRowJson(groupNoJson = """"2"""", serialNoJson = """"000002"""", licenseNameJson = """"건축공사업""""),
            )

        batch.items.size shouldBe 1
        batch.accounting.dropped shouldBe 1
    }

    /**
     * 면허명 칸의 **JSON 값을 그대로** 실은 응답으로 한 번 걷는다 — 두 test 가 그 칸 하나만 달리
     * 주므로 본문을 짓는 자리는 하나다(둘로 두면 「같은 본문에서」가 문면만의 주장이 된다).
     *
     * 본문을 손으로 짓는 이유는 fixture 의 항목 값이 문자열·`null` 뿐이라 이 축을 지을 수 없기
     * 때문이다. 값은 **JSON 조각**으로 받는다(따옴표까지 호출부가 정한다).
     */
    private fun fetchWithLicenseNameValue(licenseNameJson: String): SourceBatch<RawNoticeObservation> =
        fetchRawRows(rawRowJson(licenseNameJson = licenseNameJson))

    /**
     * 행 JSON 조각들을 그대로 실은 응답으로 한 번 걷는다 — 칸의 **타입**을 주는 자리가 이 하나다
     * (섞인 복수 행도 같은 자리에서 짓는다. 본문 짓는 블록을 둘로 두면 「같은 본문에서」가 문면만의
     * 주장이 되고, 중복 래칫도 그 사본에서 자란다).
     */
    private fun fetchRawRows(vararg rowsJson: String): SourceBatch<RawNoticeObservation> {
        val body =
            """{"response":{"header":{"resultCode":"00","resultMsg":"NORMAL SERVICE."},"body":{"items":[""" +
                rowsJson.joinToString(",") +
                """],"numOfRows":100,"pageNo":1,"totalCount":${rowsJson.size}}}}"""
        return MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            newSource(server).fetchQualificationText(fetchEvidence())
        }
    }

    /** 한 행 — 값은 **JSON 조각**으로 받는다(따옴표까지 호출부가 정한다). 기본은 전부 정상 문자열이다. */
    private fun rawRowJson(
        licenseNameJson: String = """"토목공사업"""",
        groupNoJson: String = """"1"""",
        serialNoJson: String = """"000001"""",
        mainFieldsJson: String? = null,
    ): String =
        """{"bidNtceNo":"${NOTICE_ID.number.value}","bidNtceOrd":"000","lmtGrpNo":$groupNoJson,""" +
            """"lmtSno":$serialNoJson,"lcnsLmtNm":$licenseNameJson""" +
            (mainFieldsJson?.let { ""","indstrytyMfrcFldList":$it""" } ?: "") + "}"

    /**
     * **차수 칸이 없는 행은 collection 경계에서 떨어진다**(수정 라운드 3 · Codex r2 high). 요청↔응답
     * 대조가 「차수는 있을 때만 잰다」고 적혀 있어도 그 비교는 **이 꼴에 닿지 않는다** — 공고번호·차수
     * 둘 중 하나라도 비면 `mapRawItem` 이 COL-01 로 먼저 떨어뜨리고, 잃은 행이 있는 배치는 요건
     * 결말에서 **수집 실패**다(「항목이 전부 탈락한 배치는 요건 없음이 아니다」가 그 둘째 걸음을 든다).
     *
     * 그래서 운영 사전 확인(runbook §19.2)은 차수 부재를 **계수가 아니라 중단 조건**으로 둔다. 적히면
     * 그 공고는 실패 헤더로 남아 다음 run 의 후보에서도 빠진다.
     */
    @Test
    fun `차수 칸이 없는 행은 떨어진다 — 그 응답은 적을 것이 없다`() {
        val rows =
            listOf(
                mapOf(
                    "bidNtceNo" to NOTICE_ID.number.value,
                    "lmtGrpNo" to "1",
                    "lmtSno" to "000001",
                    "lcnsLmtNm" to "토목공사업",
                ),
            )
        val body = KonepsEnvelopeFixtures.success(rows, totalCount = 1, pageNo = 1, numOfRows = 100)
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.shouldBeEmpty()
            batch.accounting.dropped shouldBe 1
            batch.accounting.dropReasons shouldBe
                mapOf(CollectionDropReason.CollectionMissingNoticeNumber to 1)
        }
    }

    /**
     * **섞인 응답** — 일부 항목만 공통 축을 싣는 꼴(수정 라운드 4 · Codex r3 medium). 사전 확인
     * (runbook §19.2)이 그 셋을 **항목들의 합집합**으로 읽으면 이 응답이 go 로 보인다: 두 항목을
     * 합치면 세 칸이 다 나온다. 거동은 **항목 단위**다 — 빠뜨린 항목만 COL-01 로 떨어지고, 잃은 행이
     * 있는 배치는 요건 결말에서 수집 실패다(그 둘째 걸음은 `KonepsRequirementSourceTest` 의
     * 「일부 행만 탈락한 배치도 완결이 아니다」가 든다). 그래서 그 절의 go 조건은 「세 칸 중 하나라도
     * 비거나 없는 **항목 수가 0**」이고, 이 test 가 그 조건이 공허하지 않음을 잰다.
     *
     * 이 아래 형제는 **전부** 빠뜨린 꼴을 잰다 — 둘이 함께 있어야 「합집합으로 읽으면 통과한다」는
     * 그 자리가 측정된다(전부 빠뜨린 꼴은 합집합으로도 붉는다).
     */
    @Test
    fun `일부 항목만 차수를 실은 섞인 응답은 그 항목만 떨어진다 — 합집합으로 읽으면 통과한다`() {
        val rows =
            listOf(
                mapOf(
                    "bidNtceNo" to NOTICE_ID.number.value,
                    "bidNtceOrd" to "000",
                    "lmtGrpNo" to "1",
                    "lmtSno" to "000001",
                    "lcnsLmtNm" to "토목공사업",
                ),
                mapOf(
                    "bidNtceNo" to NOTICE_ID.number.value,
                    "lmtGrpNo" to "1",
                    "lmtSno" to "000002",
                    "lcnsLmtNm" to "건축공사업",
                ),
            )
        servingSuccess(rows) { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            // 합집합으로 읽으면 세 칸이 다 보인다 — 그런데 받은 항목은 하나이고 하나는 떨어졌다.
            batch.items.size shouldBe 1
            batch.accounting.dropped shouldBe 1
            batch.accounting.dropReasons shouldBe
                mapOf(CollectionDropReason.CollectionMissingNoticeNumber to 1)
        }
    }

    @Test
    fun `주력분야가 문자열이 아니면 그 항목은 계약 위반으로 떨어진다`() {
        val batch = fetchRawRows(rawRowJson(mainFieldsJson = """{"field":"토목"}"""))

        batch.items.shouldBeEmpty()
        batch.accounting.dropped shouldBe 1
        batch.accounting.dropReasons shouldBe
            mapOf(CollectionDropReason.CollectionContractViolation(ContractViolationAxis.SCALE) to 1)
    }

    @Test
    fun `주력분야가 JSON null 이면 떨어뜨리지 않고 부재로 둔다`() {
        val batch = fetchRawRows(rawRowJson(mainFieldsJson = "null"))

        batch.items.size shouldBe 1
        batch.accounting.dropped shouldBe 0
    }

    @Test
    fun `resultCode 08 은 필수값 입력 에러 — bidNtceOrd 누락 시나리오, 재시도 아님`() {
        val body = KonepsEnvelopeFixtures.failure("08", "필수값 입력 에러")
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server, testKonepsHttpPolicy(maxAttempts = 3)).fetchQualificationText(fetchEvidence())

            batch.accounting.truncated shouldBe true
            batch.accounting.truncationCause shouldBe TruncationCause.InputError
            server.requestCount shouldBe 1
        }
    }

    @Test
    fun `F-1 — 제한그룹 3행이 모두 살아남는다(같은 공고, lmtGrpNo x lmtSno 축)`() {
        val rows =
            (1..3).map { sno ->
                mapOf(
                    "bidNtceNo" to NOTICE_ID.number.value,
                    "bidNtceOrd" to "000",
                    "lmtGrpNo" to "1",
                    "lmtSno" to sno.toString(),
                    "lcnsLmtNm" to "SYN-00$sno/전기공사업",
                )
            }
        val body = KonepsEnvelopeFixtures.success(rows, totalCount = 3, pageNo = 1, numOfRows = 100)
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.size shouldBe 3
            batch.accounting.received shouldBe 3
            batch.accounting.duplicate shouldBe 0
        }
    }

    @Test
    fun `G-1 — lmtGrpNo·lmtSno 가 부재한 제한그룹 행도 모두 살아남고 rowIdentifierIndeterminate 로 계수된다`() {
        val rows =
            (1..3).map {
                mapOf(
                    "bidNtceNo" to NOTICE_ID.number.value,
                    "bidNtceOrd" to "000",
                    "lcnsLmtNm" to "SYN-업종",
                )
            }
        val body = KonepsEnvelopeFixtures.success(rows, totalCount = 3, pageNo = 1, numOfRows = 100)
        MockKonepsServer.start(listOf(MockKonepsResponse.Reply(200, body))).use { server ->
            val batch = newSource(server).fetchQualificationText(fetchEvidence())

            batch.items.size shouldBe 3
            batch.accounting.duplicate shouldBe 0
            batch.accounting.rowIdentifierIndeterminate shouldBe 3
        }
    }

    /**
     * M6/6G D-6G-11 이 F-2 의 판정을 바꿨다 — `resultCode 22`(일 트래픽 한도)는 백오프로
     * 회복되지 않으므로 재시도가 거부될 호출을 더 낼 뿐이다. 재시도가 뚫는 축은 HTTP 429
     * (속도 한도, legacy 실측 「~2분 안에 회복」)이고 그 분기는 그대로다.
     */
    @Test
    fun `F-2(개정) — resultCode 22 는 일 한도라 재시도 없이 즉시 quota 소진이다`() {
        val script = listOf(MockKonepsResponse.Reply(200, KonepsEnvelopeFixtures.failure("22", "서비스 요청 제한 횟수 초과")))
        MockKonepsServer.start(script).use { server ->
            val batch = newSource(server, testKonepsHttpPolicy(maxAttempts = 3)).fetchQualificationText(fetchEvidence())

            batch.accounting.truncationCause shouldBe TruncationCause.QuotaExhausted
            batch.accounting.quotaExceeded shouldBe 1
            server.requestCount shouldBe 1
        }
    }
}

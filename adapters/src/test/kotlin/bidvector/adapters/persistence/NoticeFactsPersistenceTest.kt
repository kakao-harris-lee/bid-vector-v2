package bidvector.adapters.persistence

import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.procurement.AwardMethodName
import bidvector.procurement.BriefingPlace
import bidvector.procurement.CanonicalizationOutcome
import bidvector.procurement.ConstructionSiteRegion
import bidvector.procurement.KONEPS_COLLECTION_POLICY
import bidvector.procurement.KonepsCollectionPolicyData
import bidvector.procurement.Notice
import bidvector.procurement.NoticeDetailUrl
import bidvector.procurement.NoticeFactsObservation
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.NoticePersistResult
import bidvector.procurement.PersistOutcome
import bidvector.procurement.RawKey
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.canonicalize
import bidvector.sharedkernel.NoticeRound
import bidvector.sharedkernel.Resolution
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.postgresql.util.PSQLException
import java.time.Instant
import java.time.LocalDate

/** 제약 위반의 상태 코드(SQL 표준 23514) — DB 예외를 뭉뚱그리지 않는다(M18/18D D-47). */
private const val CHECK_VIOLATION = "23514"

private val OBSERVED_URL = "https://${TEST_NOTICE_URL_HOSTS.values.single()}/link/PNPE027_01/single/?bidPbancNo=X"

/**
 * **공고 사실 다섯과 관측 표지의 전 경로**(M18/18D D-2 · D-10 · D-13 · D-16)를 실 DB 위에서 잰다:
 * 원문 → `canonicalize` → `persist` → 열 → 복원 → 도메인.
 *
 * 하네스를 손으로 짓지 않는다(`NoticeKindTransitionTest` 와 같은 규율) — 원문은 **운영 필드 계약이 아는
 * 키**로만 만들고 명령은 **운영 정규화**가 만든다. 그래서 「등재됐는가」와 「정규화가 읽는가」가 이 test 를
 * 지나는 전제이고, 등재를 빼면 전건이 붉는다.
 */
class NoticeFactsPersistenceTest : PersistenceTestSupport() {
    private val policy: KonepsCollectionPolicyData
        get() = (KONEPS_COLLECTION_POLICY.resolve(LocalDate.of(2026, 9, 7)) as Resolution.Resolved).value

    private val firstObservedAt = Instant.parse("2026-12-01T00:00:00Z")

    private fun idOf(number: String) = NoticeId(NoticeNumber.of(number), NoticeRound.of("001"))

    private fun observationOf(
        id: NoticeId,
        observedAt: Instant,
        facts: Map<String, String>,
        endpoint: SourceEndpoint = SourceEndpoint.NOTICE_LIST,
    ): RawNoticeObservation =
        RawNoticeObservation.of(
            buildMap {
                put(RawKey("bidNtceNo"), id.number.value)
                put(RawKey("bidNtceOrd"), id.round.value)
                facts.forEach { (key, value) -> put(RawKey(key), value) }
            },
            endpoint,
            observedAt,
        )

    private fun walk(
        id: NoticeId,
        observedAt: Instant,
        facts: Map<String, String>,
        endpoint: SourceEndpoint = SourceEndpoint.NOTICE_LIST,
    ): Pair<NoticePersistResult, CanonicalizationOutcome.Normalized> {
        val observation = observationOf(id, observedAt, facts, endpoint)
        val key = appendRawObservation(observation)
        val normalized = canonicalize(observation, policy) as CanonicalizationOutcome.Normalized
        return repository().persist(normalized.command, key) to normalized
    }

    private fun repository(hosts: AllowedNoticeUrlHosts = TEST_NOTICE_URL_HOSTS) =
        JdbcNoticeRepository(dataSource(), hosts)

    private fun stored(
        id: NoticeId,
        hosts: AllowedNoticeUrlHosts = TEST_NOTICE_URL_HOSTS,
    ): Notice = requireNotNull(repository(hosts).find(id)) { "공고 행이 없다: $id" }

    private val allFive =
        mapOf(
            "cnstrtsiteRgnNm" to "서울특별시 강남구",
            "sucsfbidMthdNm" to "적격심사제-추정가격 2억원 미만인 용역",
            "dcmtgOprtnDt" to "2026-12-15 14:00:00",
            "dcmtgOprtnPlce" to "강남구청 3층 회의실",
            "bidNtceDtlUrl" to OBSERVED_URL,
        )

    private val host = TEST_NOTICE_URL_HOSTS.values.single()

    /**
     * **공백류 클래스의 등식을 정의에서 유도해 텍스트 열 셋에서 잰다**(D-26 · D-32). 네 CHECK 가 같은
     * 문자열 클래스를 쓰지만 그것은 **오늘의 사실**이다 — 한 줄만 고쳐지는 날 재지 않는 열은 미측정이
     * 된다. 그래서 세 열을 **돈다**(주소 열은 스킴 술어가 함께 걸려 별 자리다).
     *
     * 표본을 손으로 고르지 않는다 — `Char.isWhitespace()` 가 **production 이 쓰는 정의**이고 거기서
     * 뽑는다. 손으로 고른 목록이 VT·FF·CR 를 빠뜨려 CHECK 가 그 셋을 통과시킨 사고가 이 저장소에 있었다.
     *
     * **양성 대조가 함께 선다** — 집합 **밖** 글자로 된 값은 값 객체도 DB 도 **받는다**. 그 줄이 없으면
     * 「전부 거부」인 판(예: escape 표기가 평문으로 읽혀 클래스가 엉뚱해진 판)도 초록으로 지나간다.
     */
    @Test
    fun `텍스트 열 셋의 CHECK 와 값 객체는 정의에서 유도한 공백 전체 집합에 같은 답을 낸다`() {
        val id = idOf("FACTS-WS-CHECK")
        walk(id, firstObservedAt, allFive).first.write shouldBe PersistOutcome.Inserted

        val whitespaceCodePoints = (0x0000..0x3001).filter { it.toChar().isWhitespace() }
        whitespaceCodePoints shouldContainAll listOf(0x000B, 0x000C, 0x000D)
        val rejected = listOf("") + whitespaceCodePoints.map { it.toChar().toString() } + listOf("\r\n")

        val columns: List<Triple<String, (String) -> String?, String>> =
            listOf(
                Triple("construction_site_region", { raw -> ConstructionSiteRegion.of(raw)?.value }, "서울특별시 강남구"),
                Triple("award_method_name", { raw -> AwardMethodName.of(raw)?.value }, "적격심사제"),
                Triple("briefing_place", { raw -> BriefingPlace.of(raw)?.value }, "강남구청 3층 회의실"),
            )

        columns.forEach { (column, valueObject, sane) ->
            rejected.forEach { value ->
                withClue("$column 거부 — codepoints=${value.map { it.code }}") {
                    shouldThrow<PSQLException> { plant(id, column, value) }
                    valueObject(value).shouldBeNull()
                }
            }
            withClue("$column 양성 대조 — 집합 밖 글자는 둘 다 받는다") {
                plant(id, column, sane)
                valueObject(sane) shouldBe sane
            }
        }
    }

    /**
     * **값 객체가 받는 주소는 DB 도 받는다**(D-25). 둘째 겹(CHECK)이 첫째 겹(값 객체)보다 좁으면, 그 꼴이
     * 오는 날 쓰기가 제약 위반으로 터지고 수집 전체가 선다 — 길이 축에는 그 비대칭을 막는 test 가 있는데
     * 스킴 축에는 없었다. 표본은 **값 객체가 받는다는 것을 같은 test 가 먼저 단언**한다(공허해지지 않게).
     */
    @Test
    fun `값 객체가 받는 주소 전부를 DB 도 받는다`() {
        val samples =
            listOf(
                "관측된 꼴" to OBSERVED_URL,
                "대문자 스킴" to "HTTPS://$host/a",
                "섞인 스킴" to "hTtPs://$host/a",
                "대문자 호스트" to "https://${host.uppercase()}/a",
                "경로 없음" to "https://$host",
                "퍼센트" to "https://$host/a%2Fb",
                "질의 바로" to "https://$host?x=1",
                "조각 바로" to "https://$host#a",
                "질의와 조각" to "https://$host/a?x=1#b",
            )
        // **두 목록은 서로를 가리킨다**(D-33): 꼴을 넓히는 변경은 이 목록과 값 객체 쪽 양성 표본 목록
        // **둘 다**에 표본을 더한다. 모듈이 달라 한 자리에서 올 수 없고, 한쪽만 늘면 그 꼴은 둘째 겹에서
        // 미측정이 된다.

        samples.forEachIndexed { index, (label, url) ->
            withClue("$label — 값 객체가 받는 표본이어야 한다") {
                NoticeDetailUrl.restore(url, TEST_NOTICE_URL_HOSTS)?.value shouldBe url
            }
            val id = idOf("FACTS-SCHEME-$index")
            val (result, normalized) = walk(id, firstObservedAt, allFive + ("bidNtceDtlUrl" to url))
            withClue("$label — DB 도 받아야 한다") {
                result.write shouldBe PersistOutcome.Inserted
                normalized.factTally.rejectedValues shouldBe 0
                stored(id).facts.noticeDetailUrl?.value shouldBe url
            }
        }
    }

    /**
     * **주소 열의 CHECK 는 거절 방향도 잰다**(D-42 · verifier M-2). 앞 test 는 「값 객체가 받는 것을
     * DB 도 받는다」를 재서 **등식의 한 방향**만 닫았다 — 그래서 스킴 술어를 늘 참으로 바꿔도 초록이다.
     * 값 객체를 거치지 않고 **직접 심는** 꼴로 그 술어가 실제로 막는지를 잰다.
     *
     * 표본은 **꼴만** 적는다(동작하는 완성형 주소를 evidence·test 에 남기지 않는다): 평문 스킴 하나와
     * 스크립트 스킴 꼴 하나. 둘 다 값 객체가 먼저 거부하는 값이고, 이 test 가 재는 것은 **둘째 겹**이다.
     */
    @Test
    fun `값 객체를 거치지 않고 심은 축 밖 스킴은 CHECK 가 거절한다`() {
        val id = idOf("FACTS-SCHEME-REJECT")
        walk(id, firstObservedAt, allFive).first.write shouldBe PersistOutcome.Inserted

        listOf(
            "평문 스킴" to "http://$host/a",
            "스크립트 스킴 꼴" to "javascript" + ":" + "void(0)",
            "스킴 없음" to "//$host/a",
        ).forEach { (label, url) ->
            withClue("$label — 값 객체가 먼저 거부한다") {
                NoticeDetailUrl.restore(url, TEST_NOTICE_URL_HOSTS).shouldBeNull()
            }
            withClue("$label — 그것을 건너뛰고 심어도 CHECK 가 거절한다") {
                // **사유까지 본다**(D-47) — DB 예외면 무엇이든 받으면 「제약이 막았다」와 「다른 이유로
                // 터졌다」가 같은 값이 된다. 제약 위반의 상태 코드만 받는다.
                shouldThrow<PSQLException> { plantDetailUrl(id, url) }.sqlState shouldBe CHECK_VIOLATION
            }
        }
    }

    /**
     * **긴 주소를 심고 읽는다**(D-24 넷째). 읽기 쪽 발화를 잡는 유일한 자리다 — 쓰기에서 지난 값이
     * 복원에서 죽으면 그 행을 담은 응답이 영구히 실패한다. 길이 상한은 두지 않으므로(D-12) 이 test 가
     * 재는 것은 「길어도 왕복한다」다.
     */
    @Test
    fun `수십만 글자의 주소도 열에 서고 복원이 같은 값을 낸다`() {
        val long = "https://$host/" + "a".repeat(500_000)
        val id = idOf("FACTS-LONG-URL")

        val (result, normalized) = walk(id, firstObservedAt, allFive + ("bidNtceDtlUrl" to long))

        result.write shouldBe PersistOutcome.Inserted
        normalized.factTally.rejectedValues shouldBe 0
        stored(id).facts.noticeDetailUrl?.value shouldBe long
    }

    @Test
    fun `다섯이 열에 서고 복원이 같은 값을 낸다 — 표지는 참이다`() {
        val id = idOf("FACTS-ROUNDTRIP")

        val (result, normalized) = walk(id, firstObservedAt, allFive)

        result.write shouldBe PersistOutcome.Inserted
        normalized.factTally.rejectedValues shouldBe 0
        normalized.factTally.carriedDetailUrls shouldBe 1
        val notice = stored(id)
        notice.facts.constructionSiteRegion?.value shouldBe "서울특별시 강남구"
        notice.facts.awardMethodName?.value shouldBe "적격심사제-추정가격 2억원 미만인 용역"
        notice.facts.briefingAt shouldBe Instant.parse("2026-12-15T05:00:00Z")
        notice.facts.briefingPlace?.value shouldBe "강남구청 3층 회의실"
        notice.facts.noticeDetailUrl?.value shouldBe OBSERVED_URL
        notice.facts.observation shouldBe NoticeFactsObservation.OBSERVED
    }

    /** 다섯이 하나도 없는 관측도 **항목은 산다** — 표지는 그래도 참이다(공고 목록을 걷었다). */
    @Test
    fun `사실이 없는 공고 목록 관측도 표지를 세운다 — 칸은 비어 있다`() {
        val id = idOf("FACTS-EMPTY")

        val (_, normalized) = walk(id, firstObservedAt, emptyMap())

        normalized.factTally.rejectedValues shouldBe 0
        normalized.factTally.carriedDetailUrls shouldBe 0
        val notice = stored(id)
        notice.facts.noticeDetailUrl.shouldBeNull()
        notice.facts.briefingAt.shouldBeNull()
        notice.facts.observation shouldBe NoticeFactsObservation.OBSERVED
    }

    /**
     * **표지는 공고 목록 관측만 세운다**(D-10). 다른 갈래의 관측은 사실 다섯을 싣지 않으므로 표지도
     * 세우지 않는다 — 세우면 그 공고의 빈 칸이 「원문에 없었다」로 읽힌다.
     */
    @Test
    fun `다른 갈래 관측은 표지를 세우지 않는다`() {
        val id = idOf("FACTS-OTHER-ENDPOINT")

        walk(id, firstObservedAt, allFive, SourceEndpoint.OPENING_RESULT_LIST)

        stored(id).facts.observation shouldBe NoticeFactsObservation.NOT_OBSERVED
    }

    /** 존재 가드 — 유입에 값이 없으면 **기존을 지킨다**(서술 축과 같은 규칙). */
    @Test
    fun `재수집에 값이 없으면 기존 사실을 지우지 않는다`() {
        val id = idOf("FACTS-KEEP")
        walk(id, firstObservedAt, allFive)

        walk(id, firstObservedAt.plusSeconds(3600), emptyMap())

        val notice = stored(id)
        notice.facts.noticeDetailUrl?.value shouldBe OBSERVED_URL
        notice.facts.briefingPlace?.value shouldBe "강남구청 3층 회의실"
    }

    /** 표지는 **한 번 서면 내려가지 않는다**(D-10) — 다른 갈래의 갱신이 그것을 거짓으로 되돌리지 않는다. */
    @Test
    fun `표지는 내려가지 않는다`() {
        val id = idOf("FACTS-FLAG-STICKY")
        walk(id, firstObservedAt, allFive)

        walk(id, firstObservedAt.plusSeconds(3600), emptyMap(), SourceEndpoint.OPENING_RESULT_LIST)

        stored(id).facts.observation shouldBe NoticeFactsObservation.OBSERVED
    }

    /**
     * **버리고 센다 — 자르지 않는다**(D-12 · D-16 ⓐ). 상한을 넘는 라벨과 축을 못 지난 주소와 꼴을 어긴
     * 일시가 한 관측에 함께 와도 **공고는 산다**(현장설명 일시의 해석 실패가 항목을 떨구지 않는다 —
     * 마감·개찰과 다른 점).
     */
    @Test
    fun `상한 초과·축 밖 주소·꼴 어긴 일시는 그 칸만 비우고 세 자리가 센다`() {
        val id = idOf("FACTS-REJECTED")
        val bad =
            mapOf(
                "sucsfbidMthdNm" to "가".repeat(AwardMethodName.MAX_LENGTH + 1),
                "bidNtceDtlUrl" to "https://evil.example/a",
                "dcmtgOprtnDt" to "2026년 12월 15일 오후 두 시",
                "cnstrtsiteRgnNm" to "서울특별시",
            )

        val (result, normalized) = walk(id, firstObservedAt, bad)

        result.write shouldBe PersistOutcome.Inserted
        normalized.factTally.rejectedValues shouldBe 3
        normalized.factTally.carriedDetailUrls shouldBe 0
        val notice = stored(id)
        notice.facts.awardMethodName.shouldBeNull()
        notice.facts.noticeDetailUrl.shouldBeNull()
        notice.facts.briefingAt.shouldBeNull()
        // 멀쩡한 칸은 그대로 — 거부가 항목을 오염시키지 않는다.
        notice.facts.constructionSiteRegion?.value shouldBe "서울특별시"
    }

    /**
     * **값 객체의 상한과 DB CHECK 가 같은 수다**(V34 · `AwardMethodName.MAX_LENGTH`). 두 자리에 사는 값
     * 이라 어긋나면 한쪽만 막는다 — 상한까지는 저장되고 **한 글자를 넘기면 DB 가 거절한다**를 직접 잰다
     * (운영 경로로는 값 객체가 먼저 막으므로 이 단언은 SQL 로 심는다).
     */
    @Test
    fun `낙찰 방식 길이 CHECK 는 값 객체의 상한과 같은 수다`() {
        val id = idOf("FACTS-CHECK-LIMIT")
        walk(id, firstObservedAt, emptyMap())

        plantAwardMethodName(id, "가".repeat(AwardMethodName.MAX_LENGTH))

        shouldThrow<PSQLException> { plantAwardMethodName(id, "가".repeat(AwardMethodName.MAX_LENGTH + 1)) }

        // **수는 같고 단위가 다르다** — 값 객체는 UTF-16 코드 단위(`length`)로, CHECK 는 글자 수로 잰다.
        // 보조 평면 글자는 코드 단위 둘이라 두 수가 갈리고, 방향은 「값 객체가 더 좁다」다: 값 객체가
        // 부재로 읽는 길이를 DB 는 받는다(fail-closed — 쓰기가 터지지 않고 D-16 ⓐ 가 센다).
        // 코드 단위로는 상한을 **넘고**(2×(700/2+1) = 702) 글자 수로는 **안 넘는다**(351).
        val supplementary = "\uD835\uDC00".repeat(AwardMethodName.MAX_LENGTH / 2 + 1)
        supplementary.length shouldBe AwardMethodName.MAX_LENGTH + 2
        AwardMethodName.of(supplementary).shouldBeNull()
        plantAwardMethodName(id, supplementary)
    }

    /**
     * **우회 16 · 값 획득 축 ⓒ** — 허용 목록 **밖** 호스트를 직접 SQL 로 심어도 그 행은 응답에 실리지
     * 않는다. 열의 CHECK 는 스킴만 보므로(호스트 축은 일부러 SQL 에 없다) 심는 것 자체는 선다 — 막는
     * 것은 **복원이 같은 네 축을 다시 지난다**는 사실이다(D-13).
     */
    @Test
    fun `허용 목록 밖 호스트를 심은 행은 복원이 부재로 읽는다`() {
        val id = idOf("FACTS-PLANTED-HOST")
        walk(id, firstObservedAt, allFive)

        plantDetailUrl(id, "https://evil.example/a")

        stored(id).facts.noticeDetailUrl.shouldBeNull()
    }

    /** 같은 꼴로 **허용 목록이 좁아진 뒤**의 옛 값도 되살아나지 않는다(D-13 의 첫째 사유). */
    @Test
    fun `허용 목록이 좁아지면 저장된 값이 되살아나지 않는다`() {
        val id = idOf("FACTS-NARROWED")
        walk(id, firstObservedAt, allFive)

        val narrowed = AllowedNoticeUrlHosts(setOf("other.example"))

        stored(id, narrowed).facts.noticeDetailUrl.shouldBeNull()
        stored(id).facts.noticeDetailUrl?.value shouldBe OBSERVED_URL
    }

    private fun plantDetailUrl(
        id: NoticeId,
        url: String,
    ) = plant(id, "notice_detail_url", url)

    private fun plantAwardMethodName(
        id: NoticeId,
        name: String,
    ) = plant(id, "award_method_name", name)

    /**
     * 직접 SQL 로 한 칸을 심는다 — **운영 경로에 그런 쓰기가 없다**(그래서 이 자리가 test 에만 있다).
     * 열 이름을 인자로 받되 **이 파일의 상수**만 넘어온다(호출부가 그 자리를 든다).
     */
    private fun plant(
        id: NoticeId,
        column: String,
        value: String,
    ) = dataSource().connection.use { connection ->
        connection
            .prepareStatement("UPDATE notice SET $column = ? WHERE notice_number = ? AND notice_round = ?")
            .use { statement ->
                statement.setString(1, value)
                statement.setString(2, id.number.value)
                statement.setString(3, id.round.value)
                statement.executeUpdate()
            }
    }
}

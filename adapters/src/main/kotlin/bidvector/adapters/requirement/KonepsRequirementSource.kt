package bidvector.adapters.requirement

import bidvector.procurement.CollectionAccounting
import bidvector.procurement.DocumentSourcePort
import bidvector.procurement.FieldConcept
import bidvector.procurement.KonepsFieldContractRegistry
import bidvector.procurement.NoticeId
import bidvector.procurement.NoticeNumber
import bidvector.procurement.QualificationFetchDecision
import bidvector.procurement.RawNoticeObservation
import bidvector.procurement.SourceBatch
import bidvector.qualification.RequirementCollection
import bidvector.sharedkernel.NoticeRound
import bidvector.workflow.collection.RequirementFetchOutcome
import bidvector.workflow.collection.RequirementMainFields
import bidvector.workflow.collection.RequirementSourcePort

/**
 * 자격 원문 조회 → 요건 수집(M17/17I D-2) — `DocumentSourcePort` 의 응답을 use case 가 소비하는
 * 결말로 옮긴다. **조립뿐이다**: 원문 판독은 [toRequirementCollection], 호출은 어댑터가 한다.
 *
 * **「답하지 못했다」를 응답의 계수에서 읽는다.** 쿼터 초과·backoff 건너뜀·절단이 있으면 그 호출은
 * 요건을 말하지 않았다 — 그 상태에서 항목이 0 인 것을 「요건 없음」으로 적으면, 쿼터가 바닥난 날
 * 전 공고가 「면허 제한 없음」으로 적히고 그 거짓은 **영구**다(다음 run 이 그 공고를 다시 부르지
 * 않는다). 그래서 계수가 하나라도 서 있으면 적지 않는다.
 *
 * **항목 회계도 같은 축이다**(D-4b · Codex r1 high · vr r1 F-3 · P2). 앞 판은 거절 계수 셋만 보고
 * `dropped`·`duplicate`·원천 총수를 보지 않았다 — 행을 잃은 응답이 **완결 수집**으로 적히면 그
 * 공고의 요구 집합이 느슨해진 채 영구히 남고, 그룹 안이 AND 라 가짜 `Eligible` 쪽으로 기운다.
 * 셋을 가른다. ⓐ **덜 받았다**(원천이 말한 총수와 받은 수가 다르다 · 쪽이 남았다) → 원천 결말이라
 * **적지 않는다**(다음 run 이 다시 집는다) ⓑ **받은 뒤 잃었다**(탈락·중복) → 결정적이라 재실행이
 * 같은 답을 받으므로 **수집 실패로 적는다**(`unrepresentable` 로 센다 · 쿼터를 다시 태우지 않는다)
 * ⓒ 잃은 것이 없다 → 그대로 적는다.
 *
 * **응답이 요청한 공고의 것인지 대조한다**(D-8b · Codex r1 high). 행마다 실린 공고번호·차수를
 * 요청한 키와 맞대고, 어긋나면 적지 않고 **멈춘다**(`ResponseMismatched`) — 요청한 키로 적으면
 * 정정 전 요건이 정정 후 공고에 붙고 그 공고는 이어 돌기에서 빠진다. 식별자를 읽는 길도 **필드
 * 계약**이다(`bidNtceNo`·`bidNtceOrd` 의 `presentIn` 에 이 엔드포인트가 이미 있다 — 원문을 직접
 * 들여다보지 않는다).
 *
 * 전송 예외는 **삼키지 않는다** — 형제 수집 갈래와 같이 러너까지 올라가 원인 코드 한 줄과 종료
 * 코드 1 로 끝난다. 여기서 `catch` 하면 「호출이 실패했는데 run 은 성공」이 된다.
 */
class KonepsRequirementSource(
    private val documents: DocumentSourcePort,
    private val contracts: KonepsFieldContractRegistry,
) : RequirementSourcePort {
    /**
     * 결말 넷을 **표로** 가른다 — 순서가 뜻이다. 답하지 못한 호출이 먼저고(적을 것이 없다), 다른
     * 공고의 응답이 그다음이며(적으면 영구히 틀린다), 잃은 행이 셋째다(적으면 영구히 느슨하다).
     * 마지막 자리만 적는다.
     */
    override fun collect(evidence: QualificationFetchDecision.Fetch): RequirementFetchOutcome {
        val batch = documents.fetchQualificationText(evidence)
        return when {
            !batch.answered() -> {
                RequirementFetchOutcome.SourceUnavailable(batch.accounting.truncationCause)
            }

            batch.items.any { !it.echoes(evidence.noticeId) } -> {
                RequirementFetchOutcome.ResponseMismatched
            }

            batch.accounting.lostRows() -> {
                // 담을 수 없는 답에는 실을 행이 없다 — 덧붙임을 **값으로** 말한다(기본값이 없다).
                RequirementFetchOutcome.Answered(
                    RequirementCollection.CollectionFailed,
                    RequirementMainFields.EMPTY,
                )
            }

            else -> {
                answeredOf(batch.items)
            }
        }
    }

    /**
     * 요청한 공고·차수의 행인가. **차수는 있을 때만 잰다** — 조달청 문서가 이 오퍼레이션의 필수
     * 항목으로 적는 것은 `bidNtceNo` 하나이고 `bidNtceOrd` 의 실제 유무는 **미측정**이다(실 응답
     * 표본 0).
     *
     * **그 「없을 때」가 이 자리에 닿지 않는다**(수정 라운드 3 · Codex r2 high — 실측). 차수 칸이
     * 비면 `mapRawItem` 이 그 행을 **수집 경계에서** 떨어뜨리고(COL-01 — 공고번호·차수 둘 중 하나라도
     * 비면 탈락) 잃은 행이 있는 배치는 [RequirementCollection.CollectionFailed] 로 적힌다. 그래서 이
     * 접속사는 **지금의 경로가 아니라 그 매퍼가 차수를 옵션으로 바꾸는 날**의 방어다 — 그 날 이
     * 술어가 번호만으로 통과시키는 것이 의도다(없는 칸으로 전수를 멈추면 첫 실 run 이 아무것도 채우지
     * 못한다). 운영의 사전 확인(runbook §19.2)은 그 사이 차수 부재를 **중단 조건**으로 둔다 — 적히는
     * 것이 실패 헤더이고 그 공고는 다음 run 의 후보에서도 빠지기 때문이다.
     *
     * 차수 비교는 **제로패딩을 맞춘 뒤** 한다(`"0"` 과 `"000"` 은 같은 차수다 — R-QUAL-05 의 그
     * 회귀가 값 객체 밖에서 다시 나오지 않게 어댑터가 정규화한다). 숫자가 아닌 값은 어긋남이다.
     */
    private fun RawNoticeObservation.echoes(requested: NoticeId): Boolean {
        val number = cell(contracts, FieldConcept.NOTICE_NUMBER)?.let(NoticeNumber::ofOrNull)
        val round = cell(contracts, FieldConcept.NOTICE_ROUND)
        return number == requested.number && (round == null || round.echoesRound(requested.round))
    }

    private fun String.echoesRound(requested: NoticeRound): Boolean =
        all { it.isDigit() } && padStart(requested.value.length, '0') == requested.value

    /**
     * 「성공 + 항목 0」은 **요건 없음**이다([RequirementCollection.Collected] 의 빈 행) — 판독기의
     * `DataAbsent` 는 「저장된 것이 없다」는 읽기 쪽 어휘라 쓰기 경로가 쓸 수 없다. 이 자리가 그
     * 두 어휘를 가르는 유일한 지점이고, use case 는 `DataAbsent` 를 받으면 생성자에서 거부한다.
     *
     * 주력분야 덧붙임은 변환이 낸 것을 **그대로** 싣는다(M19/19A D-5) — 이 어댑터는 그 값을 읽지
     * 않는다. 항목 0 의 답에는 실을 행이 없으므로 덧붙임도 비어 있다.
     */
    private fun answeredOf(items: List<RawNoticeObservation>): RequirementFetchOutcome.Answered {
        val conversion = toRequirementConversion(items, contracts)
        return when (conversion.collection) {
            RequirementCollection.DataAbsent -> {
                RequirementFetchOutcome.Answered(
                    RequirementCollection.Collected(emptyList()),
                    RequirementMainFields.EMPTY,
                )
            }

            else -> {
                RequirementFetchOutcome.Answered(conversion.collection, conversion.mainFields)
            }
        }
    }
}

/**
 * 원천이 **답했다** — 절단이 없고(깃발·사유 둘 다) **원천이 말한 총수를 다 받았다**. 쪽이 남아
 * 있는 것(`next`)도 「덜 받았다」다: 이 갈래는 한 공고의 요건 **전부**를 한 호출로 받는 전제이고
 * (쪽 크기 999), 남은 쪽을 두고 적으면 그 공고의 요구 집합이 조용히 좁아진다.
 *
 * **총수 부재는 완결이 아니다**(수정 라운드 3 · Codex r2 high). 앞 판은 `sourceTotal == null` 을
 * 통과 사유로 **명시**해 `totalCount` 없는 성공 봉투를 명시적 0 건과 같은 값으로 냈다 — 「받은 것이
 * 전부인가」를 아무도 말하지 않은 상태를 0 건 완결로 적으면 그 공고가 다음 run 의 후보에서 빠져 그
 * 거짓이 영구히 남는다. 문서화된 데이터 없음(`03`)은 이 꼴이 아니다: 그 분기는 어댑터가 총수를
 * **0 으로** 적는다(`KonepsPageAccumulator.recordNoData`).
 *
 * **중간 시도의 쿼터 신호는 보지 않는다**(수정 라운드 3 · Codex r2 medium). `quotaExceeded` 는 최종
 * 실패만 세는 칸이 아니라 **재시도 전에 받은 429** 도 센다(`429 → 429 → 200` 이
 * `truncated=false, quotaExceeded=2`). 그 계수를 완결 술어에 두면 재시도가 뚫어 **이미 받은 완전한
 * 응답**을 버리고 다음 run 이 같은 호출을 다시 태운다. 쿼터가 실제로 바닥난 run 은 절단이고
 * (사유 `QuotaExhausted`) 성공 쪽이 없어 총수도 없으므로 **아래 두 축이 그대로 잡는다**.
 *
 * **`next == null` 은 오늘 앞의 `!truncated` 가 함의한다**(cr r2 N-4) — cursor 는 재개 가능한 절단에서만
 * 서고(`KonepsPageUriBuilder.nextCursor()`) 절단은 사유와 깃발을 함께 남긴다. 그래도 접속사를 지우지
 * 않는 이유는 그 함의가 **다른 파일의 불변**이라는 것이다: 거기서 깃발 없이 cursor 를 내는 날 이
 * 술어가 조용히 넓어지고, 그 결과는 「요건의 일부만 영구히 적힌 공고」다. 접속사는 그 불변에 기대지
 * 않겠다는 선언이고, 그것이 죽은 코드가 아니라 **재는 축**이라는 것은 test 가 든다
 * (`쪽이 남은 배치는 완결이 아니다`).
 *
 * **그 대칭으로 `truncationCause == null` 은 없다**(cr r4 R4-1). 그 함의는 다른 파일이 아니라
 * **같은 타입의 `require`** 가 든다(`CollectionAccounting` 의 `require(truncated == (truncationCause
 * != null))`) — 읽는 사람이 한 자리에서 확인할 수 있고, 느슨해지는 날은 그 생성자가 깨지는 날이다.
 * 위의 `next` 와 가르는 선이 그것이다: 불변이 **밖에** 있으면 접속사를 둔다.
 */
private fun SourceBatch<*>.answered(): Boolean =
    accounting.backoffSkipped == 0 &&
        !accounting.truncated &&
        next == null &&
        accounting.sourceTotal == accounting.received

/** 받은 뒤 **잃은 행** — 탈락·중복은 결정적이다(재실행이 같은 답을 받는다). */
private fun CollectionAccounting.lostRows(): Boolean = dropped > 0 || duplicate > 0

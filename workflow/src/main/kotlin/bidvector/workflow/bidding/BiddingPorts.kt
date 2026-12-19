package bidvector.workflow.bidding

import bidvector.bidding.ActorKind
import bidvector.bidding.BidCase
import bidvector.bidding.BidCaseId
import bidvector.bidding.BidCommandTag
import bidvector.bidding.BidDraft
import bidvector.bidding.BidKind
import bidvector.bidding.BidRecordEntry
import bidvector.bidding.BidState
import bidvector.bidding.BidStateTag
import bidvector.bidding.NoticeKey
import bidvector.bidding.TransitionEffect
import bidvector.bidding.TransitionReason
import bidvector.sharedkernel.AccountId
import java.time.Instant

/**
 * 전이가 **저장에 넣을 수 있는 형태** — `internal constructor` 다(`AppliedStrategy` 선례).
 *
 * 왜 닫는가: [BidCaseStorePort.applyTransition] 이 이 타입만 받으므로, `bidding.applyCommand`
 * 를 밖에서 직접 몰아 얻은 `TransitionOutcome.Accepted` 로는 **저장에 닿을 수 없다.** 커널
 * 자체는 domain 모듈의 public 함수라(그것이 `bidding` 모듈의 존재 이유다) `internal` 로 닫을
 * 수 없고, 대신 **저장 경계**를 닫는다. `app` 쪽은 한 겹 더 막혀 있다 — controller 는 포트가
 * 아니라 use case 를 받는다(`StrategyReadController` 의 「포트가 아니라 조회기를 받는다」).
 *
 * [expectedVersion] 은 낙관적 잠금 축이다 — 같은 건에 두 전이가 겹치면 뒤에 선 쪽이
 * [TransitionWrite.VersionConflict] 로 떨어진다(타임라인의 `UNIQUE (case_id, case_version)` 이
 * 같은 불변식의 둘째 겹).
 */
@ConsistentCopyVisibility
data class AppliedTransition internal constructor(
    val caseId: BidCaseId,
    val expectedVersion: Int,
    val command: BidCommandTag,
    val fromState: BidState,
    val next: BidState,
    val effect: TransitionEffect,
    val retroactive: Boolean,
    val reason: TransitionReason?,
    val actorKind: ActorKind,
    val actorDetail: String?,
    val occurredAt: Instant,
)

/** 전이 저장의 결과. */
sealed interface TransitionWrite {
    data object Applied : TransitionWrite

    /** 건이 없거나 **이 계정의 것이 아니다** — 둘을 구별하지 않는다(존재 여부가 새지 않게). */
    data object CaseNotFound : TransitionWrite

    /** 그 사이에 다른 전이가 끼었다. */
    data object VersionConflict : TransitionWrite
}

/** 건을 여는 결과 — 같은 (계정, 공고, 종류)에 이미 건이 있으면 **그 건을 돌려준다**(중복 생성 금지). */
sealed interface OpenCaseResult {
    data class Opened(
        val case: BidCase,
    ) : OpenCaseResult

    data class AlreadyOpen(
        val case: BidCase,
    ) : OpenCaseResult
}

/** 타임라인 한 줄 — 본문(메모 · 증빙)은 **싣지 않는다**(계약 산출물 8). */
data class TimelineEntry(
    val caseVersion: Int,
    val fromState: BidStateTag?,
    val toState: BidStateTag,
    val command: String,
    val actorKind: ActorKind,
    val actorDetail: String?,
    val reason: String?,
    val retroactive: Boolean,
    val occurredAt: Instant,
)

/**
 * 입찰 건 저장 포트 — **모든 메서드의 첫 인자가 주체([AccountId])다**(R-2, 계약 산출물 4).
 *
 * 그 자리가 서명에 있으므로 「계정 없이 부르는 조회」가 **존재할 수 없고**, 구현이 필터를
 * 빠뜨리면 소유 경계 test 가 실 DB 위에서 잡는다. 전역 · 스레드 로컬에서 주체를 꺼내는
 * 경로를 두지 않는다(§4.7 주입).
 *
 * 목록은 [BidKind] 를 **필수**로 받는다 — 페이퍼와 실투찰을 함께 내는 operation 이 서명에
 * 없다(§6.1 「같은 목록에 섞이지 않는다」).
 */
interface BidCaseStorePort {
    /**
     * 건을 담는다 — [deadlineAt] 은 그때의 **공고 마감 사본**이다(계약 D-7B-3 결정 ①). 이미 있는
     * 건이면 그 건을 돌려주고 사본을 고치지 않는다.
     */
    fun open(
        account: AccountId,
        notice: NoticeKey,
        kind: BidKind,
        at: Instant,
        deadlineAt: Instant?,
    ): OpenCaseResult

    /**
     * 마감 판정 **후보**(계약 D-7B-4 결정 ⑧) — 목록 화면이 판정을 건마다 묻지 않도록 저장소가 먼저 좁힌다:
     * [judgedStates](마감 전 넷) 중 유효 마감이 [now] 보다 지난 건과, 「마감 지남」 중 유효 마감이 미래 · 미정인 건
     * (되돌림 후보). 유효 마감은 공고 행이 있으면 그 값, 없으면 사본이다(결정 ⑥). **상위집합을 돌려줘도 된다** —
     * 판정은 use case 가 건마다 다시 하고, 이 질의는 판정을 생략할 건을 거르는 것이다.
     */
    fun settleCandidates(
        account: AccountId,
        kind: BidKind,
        judgedStates: Set<BidStateTag>,
        now: Instant,
    ): List<BidCase>

    /** 남의 건이면 `null` — 존재 여부를 흘리지 않는다. */
    fun load(
        account: AccountId,
        caseId: BidCaseId,
    ): BidCase?

    /**
     * 내 입찰함의 건 목록 — [state] 가 `null` 이면 그 종류 전부, 값이 있으면 그 상태만이다.
     *
     * [excluded] 는 **낼 수 없는 상태 집합**이다(M18/18E 계약 갱신 ① D-13 ①). 「기본 읽기는 입찰함
     * 안의 건만」을 use case 가 **집합으로** 내려 보내고 저장소는 그것을 질의 인자로 받는다 — 상태
     * 문자열을 SQL 에 박으면 그 자리가 커널의 유도와 갈린다(마감 판정 후보 질의의 선례). 비어 있으면
     * 아무것도 걸러지지 않는다.
     */
    fun list(
        account: AccountId,
        kind: BidKind,
        state: BidStateTag?,
        excluded: Set<BidStateTag>,
    ): List<BidCase>

    fun timeline(
        account: AccountId,
        caseId: BidCaseId,
    ): List<TimelineEntry>

    /**
     * 마지막 타임라인 한 줄(없으면 `null`) — 마감 판정의 되돌림 판단이 쓴다(D-7B-5 C3-L8). 기본 구현은 전 타임라인을 읽어
     * 끝을 고르고(test 이중체용), 출하 저장소는 한 줄만 읽는 질의로 바꾼다.
     */
    fun lastTransition(
        account: AccountId,
        caseId: BidCaseId,
    ): TimelineEntry? = timeline(account, caseId).lastOrNull()

    fun applyTransition(
        account: AccountId,
        applied: AppliedTransition,
    ): TransitionWrite
}

/**
 * 공고의 마감 시각 — **계정 축이 없다.** 공고는 사용자 소유 데이터가 아니라 공공 사실이라
 * 이 포트만 주체를 받지 않는다(그 예외를 여기 적어 둔다 — 적지 않으면 「빠뜨린 필터」와
 * 구별되지 않는다).
 *
 * **「행 없음」과 「값 없음」을 가른다**(계약 D-7B-4 결정 ⑥). 결과 map 의 키가 **있으면 공고 행이 있다**
 * — 그 값([NoticeDeadline.at])이 `null` 이면 공고가 마감을 정하지 않았다(미정 · 정정으로 지워짐).
 * 키가 **없으면 공고 행이 없다**(건이 공고를 FK 로 참조하지 않으므로 6B-3 파기 뒤의 상태다). 둘을 한 값으로
 * 접으면 「마감을 지운 정정」이 「파기」로 읽혀 담을 때의 낡은 사본이 판정을 지배한다.
 */
fun interface NoticeDeadlineQueryPort {
    fun deadlines(notices: Set<NoticeKey>): Map<NoticeKey, NoticeDeadline>
}

/** 공고 행이 있다는 사실과 그 행의 마감 — [at] 이 `null` 이면 마감 미정이다. */
data class NoticeDeadline(
    val at: Instant?,
)

/**
 * 입찰함 카드가 보이는 **공고 표시 칸** — 저장된 공고에서 읽기만 한다(M14/14E).
 *
 * [NoticeDeadlineQueryPort] 와 **같은 표 · 같은 키 · 같은 부재 약속**이고, 계정 축이 없는 것도
 * 같은 사유다(공고는 사용자 소유 데이터가 아니다). 두 포트를 가른 것은 값의 성질이 다르기
 * 때문이다: 마감은 [DeadlineSettlement] 가 **판정에 쓰는 입력**이고 이쪽은 화면이 **읽기만
 * 하는 표시 칸**이다. 한 값에 섞으면 판정 경로가 자기가 쓰지 않는 데이터를 들고 다니고,
 * 마감만 재는 이중체 전부가 표시 값을 지어내야 한다.
 *
 * **키 집합을 한 번에 받는다** — 목록이 건마다 묻지 않는다(N+1 을 서명이 막는다).
 */
fun interface NoticeProjectionQueryPort {
    fun projections(notices: Set<NoticeKey>): Map<NoticeKey, NoticeProjection>
}

/**
 * 키 **하나**로 묻는 자리. 포트의 서명이 집합인 것은 목록이 건마다 묻지 않게 하기 위해서이고,
 * 단건 경로도 같은 서명을 쓴다 — 포트에 단건 서명을 따로 두면 「키가 없으면 행이 없다」는
 * 약속이 **두 서명**에 생긴다. 그 되풀이를 여기 한 자리에 둔다.
 *
 * use case 의 멤버가 아니라 **포트 옆의 확장**인 이유: 이 관용구는 포트를 쓰는 모든 자리의
 * 것이지 특정 use case 의 것이 아니다.
 */
internal fun NoticeProjectionQueryPort.projectionOf(notice: NoticeKey): NoticeProjection? =
    projections(setOf(notice))[notice]

/**
 * 공고 행이 **있다**는 사실과 그 행의 표시 칸 셋. 칸이 전부 nullable 인 것은 저장 층에서 그
 * 세 열이 nullable 이기 때문이고(`notice_title`(V14) · `demand_agency_name` ·
 * `notice_agency_name`(V7)), 없는 값을 지어내지 않는다. [status] 와 [latestRound] 는 그 셋과
 * 성질이 다르다 — 행이 있으면 **언제나** 값이 있다.
 *
 * **이 값이 `null` 인 것과 칸이 `null` 인 것은 다른 사실이다.** 포트 결과 map 에 키가 없으면
 * 공고 행이 없고(보존 파기 또는 미수집 — 저장소에 묘비가 없어 둘을 가르지 못한다), 키가
 * 있는데 [title] 이 `null` 이면 행은 있고 제목 칸이 비었다. 세 칸을 nullable 스칼라로만
 * 접으면 그 둘이 같은 값이 된다 — 알림함이 같은 자리에서 같은 결론에 닿았고(`NoticeDisplay`),
 * HTTP 응답은 평탄해야 해서 실제로 납작해지므로 그 층에서는 `noticeKnown` boolean 이 이
 * 구분을 들고 간다.
 */
data class NoticeProjection(
    val title: String?,
    val demandAgencyName: String?,
    val noticeAgencyName: String?,
    /**
     * 그 공고 행의 **저장된 상태**(M19/19C). 어휘를 이 층에서 좁히지 않는다 — 알림함이 같은 값을
     * 같은 꼴(원문 문자열)로 내보내고, 번들이 아직 모르는 값을 화면이 **보이게** 내는 규율이
     * 거기 서 있다.
     */
    val status: String,
    /**
     * 같은 공고번호로 **수집된 가장 높은 차수**. 이 행 자신이 그 모집단에 들므로 값이 없을 수
     * 없다. 「그 건의 차수보다 높은가」는 여기서 정하지 않는다 — 이 포트는 건을 모르고, 그
     * 비교는 건을 쥔 자리 한 곳이 한다.
     */
    val latestRound: String,
)

/**
 * 초안이 얼릴 **공고 스냅샷을 서버가 뜬다** — 요청이 실어 오지 않는다.
 *
 * 이것이 위협 ③(초안 스냅샷 변조)의 차단면이다: 스냅샷을 요청 본문으로 받으면 운영자가
 * 「그때 하한율이 이랬다」를 **나중에 지어낼 수 있고**, 그러면 얼린 값이 증거이기를 그친다.
 * 요청 DTO 에 스냅샷 자리가 없고(`BidCaseRequests`) 이 포트만이 값을 낸다.
 *
 * 공고가 없거나 이미 파기됐으면 `null` 이고, 그때는 초안을 만들지 않는다 — 스냅샷 없는
 * 초안은 §6.1 의 acceptance 를 만족하지 못한다.
 */
fun interface NoticeSnapshotQueryPort {
    fun snapshot(
        notice: bidvector.bidding.NoticeKey,
        takenAt: Instant,
    ): bidvector.bidding.NoticeSnapshot?
}

/**
 * 담아 둔 초안과 기록을 **되읽는다**(M17/17D ②) — 지금까지 둘은 쓰기 전용이었고, 그래서 재접속
 * 뒤 제출 폼이 빈 칸으로 섰다(`DRAFT_AMOUNT_NOT_READABLE`).
 *
 * 첫 인자가 주체다(15A) — 남의 건이면 `null` 이고 존재 여부를 흘리지 않는다([BidCaseStorePort.load]
 * 와 같은 규약).
 *
 * **초안은 append-only 이므로 「마지막」을 돌려준다**(`bid_draft` 의 트리거가 UPDATE·DELETE 를
 * 거부한다 — V21). 여러 번 제시한 건은 행이 여러 개이고, 폼이 다시 채울 것은 마지막 제시다.
 * 기록은 건마다 하나다.
 */
interface BidWorksheetReadPort {
    fun latestDraft(
        account: AccountId,
        caseId: BidCaseId,
    ): BidDraft?

    fun record(
        account: AccountId,
        caseId: BidCaseId,
    ): BidRecordEntry?
}

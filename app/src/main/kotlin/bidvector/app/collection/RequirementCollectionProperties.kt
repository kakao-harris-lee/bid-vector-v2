package bidvector.app.collection

import bidvector.workflow.notice.NoticeSearchLimits
import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.YearMonth

/**
 * 요건 수집 갈래의 입력(M17/17I D-2 · D-8) — `bidvector.requirement-collection.mode=once` 일 때만
 * 바인딩된다. **상한과 경로에 기본값이 없다**(형제 갈래와 같은 규율): 호출 상한 둘·후보 창·쪽
 * 크기·실행 상태 디렉터리를 설정이 줘야 한다. 코드가 「안전한 기본값」을 지어내면 운영자 승인 범위
 * 밖의 실 호출이 조용히 가능해진다.
 *
 * 범위 밖 값은 **기동 거부**다 — 게이트웨이가 무엇을 하는지 모르는 수로 실 수집이 도는 길을 열지
 * 않는다(형제 갈래의 `rowsPerPage` 와 같은 논거).
 */
@ConfigurationProperties(prefix = "bidvector.requirement-collection")
data class RequirementCollectionProperties(
    /**
     * 하루 호출 상한 — **승인 상한 원장과 run 예산이 함께 읽는 값**이다(배선 KDoc).
     *
     * **0 은 거절한다**(아래 `require`). 앞 판의 문면은 0 을 「연습 run」으로 적었는데 코드와
     * 래퍼 정규식 둘 다 그것을 거부하고, 그 문장을 읽은 운영자는 매 run 기동 실패를 받는다
     * (cr r1 medium). 끄는 자리는 이 값이 아니라 `mode` 와 타이머다 — 상한 0 으로 도는 run 은
     * 후보만 걷고 원장에 「그날 돌았다」를 남겨 **다음 run 의 판독을 흐린다**.
     */
    val callsPerDay: Int,
    /** 이 갈래가 통틀어 낼 호출 상한 — 원장이 재기동을 가로질러 센다. */
    val callsTotal: Int,
    /**
     * 후보 창 — **마감이 남은 공고**를 지금부터 며칠까지 볼지. 요건은 마감 전에만 쓸모가 있어
     * (판정이 그 공고를 고를 때 읽는다) 지난 공고를 채우지 않는다.
     */
    val deadlineWindowDays: Long,
    /** 후보 쪽 크기 — 검색 계약의 상한 안이어야 한다. */
    val pageSize: Int,
    /** 한 조회가 받을 행 수 — 상한은 게이트웨이의 것이다(형제 갈래와 같은 한 자리에서 온다). */
    val rowsPerPage: Int = KONEPS_MAX_ROWS_PER_PAGE,
    /**
     * 자격 원문 오퍼레이션 경로 — 입찰공고정보서비스의 오퍼레이션 15.
     *
     * **`02` 판이다**: 2026-11-03 개편으로 그 서비스의 base 가 `BidPublicInfoService02` 가 되고
     * 오퍼레이션 이름에 `02` 가 붙었다(capability map `OPEN-M9-PORTAL-02-SPLIT-OPERATIONS` 이
     * 「그 port 가 배선될 때 `…LicenseLimit02` 를 쓴다」고 미리 적어 둔 그 자리다). 응답 필드가
     * 바뀌었는지는 **실 호출 없이는 모른다** — 첫 실 run 전에 runbook §8 사전 확인 1 호출로 본다.
     */
    val operationPath: String = LICENSE_LIMIT_OPERATION_PATH,
    /**
     * 실행 상태 디렉터리 — 저장소 **밖** 경로이고 형제 갈래와 **다른 디렉터리**다. 상한 회계가 그
     * 디렉터리에서 seed 되므로 공유하면 이 갈래의 상한이 남의 호출로 소진된다. 없으면 기동 거부다
     * (경로 오타 하나로 빈 디렉터리가 생기면 승인 상한이 0 에서 다시 시작한다).
     */
    val runStateDir: String,
    /**
     * **래퍼가 붙인 회계 기간**(`yyyy-MM`) — 상한 회계가 실제로 어느 달의 원장에서 seed 되는지를
     * 러너가 알 수 있는 유일한 길이다(M17/17I 라운드 4 · Codex r3 high).
     *
     * 실행 상태 디렉터리는 host 쪽에서 `<갈래>/<yyyy-MM>` 이지만 **컨테이너 안의 경로는 고정**이라
     * (`-v <달 디렉터리>:/var/lib/bidvector-run-state`) 붙은 달이 경로에서 보이지 않는다. 그래서
     * 래퍼가 고른 달을 **값으로** 받아 기동 날짜와 대조한다 — 둘이 갈리는 기동(달 경계 자정을
     * 가로지른 run)은 지난 달 원장에서 **오늘치 0** 을 읽어 승인 상한을 하루에 두 번 연다.
     *
     * 기본값이 없다 — 이 값이 없으면 대조가 조용히 사라진다(형제 필수 속성과 같은 규율).
     */
    val accountingPeriod: String,
) {
    init {
        require(callsPerDay >= 1) { "bidvector.requirement-collection.calls-per-day 는 1 이상이어야 한다: $callsPerDay" }
        require(callsTotal >= callsPerDay) {
            "bidvector.requirement-collection.calls-total 이 하루 상한보다 작다: $callsTotal < $callsPerDay"
        }
        require(deadlineWindowDays > 0) { "bidvector.requirement-collection.deadline-window-days 는 1 이상이어야 한다" }
        require(pageSize in 1..NoticeSearchLimits.MAX_PAGE_SIZE) {
            "bidvector.requirement-collection.page-size 는 1..${NoticeSearchLimits.MAX_PAGE_SIZE} 안이어야 한다: $pageSize"
        }
        require(rowsPerPage in 1..KONEPS_MAX_ROWS_PER_PAGE) {
            "bidvector.requirement-collection.rows-per-page 는 1..$KONEPS_MAX_ROWS_PER_PAGE 안이어야 한다: $rowsPerPage"
        }
        require(operationPath.isNotBlank()) { "bidvector.requirement-collection.operation-path 가 비어 있다" }
        require(runCatching { YearMonth.parse(accountingPeriod) }.isSuccess) {
            "bidvector.requirement-collection.accounting-period 가 yyyy-MM 꼴이 아니다: $accountingPeriod"
        }
    }
}

private const val LICENSE_LIMIT_OPERATION_PATH = "getBidPblancListInfoLicenseLimit02"

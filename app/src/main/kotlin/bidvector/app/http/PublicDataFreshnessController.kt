package bidvector.app.http

import bidvector.workflow.freshness.BranchFreshness
import bidvector.workflow.freshness.DataFreshness
import bidvector.workflow.freshness.ReadDataFreshnessUseCase
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * **인증 없이 읽는 신선도 투영**(M17/17M · 계약 D-1·D-4) — host 밖의 감시자가 「이 서비스가
 * 살아 있고 자료가 낡지 않았는가」를 보는 자리다.
 *
 * **인증된 표면과 원천은 같고 투영이 다르다.** 받는 것은 [ReadDataFreshnessUseCase] 하나이고
 * (신선도 커널과 정책은 `internal` 이라 다른 진입점이 없다) 문턱도 달력 구역도 이 층이 고르지
 * 않는다. 그래서 **밖에 문턱 사본이 서지 않는다** — 공개 응답이 나르는 것은 커널이 이미 내린
 * 판정이고, 감시자가 날짜를 받아 다시 재는 길이 애초에 없다.
 *
 * **계약이 경고한 「문턱이 느슨해진다」가 이 꼴에서는 성립하지 않는다**: 문턱을 host 가 쥐므로
 * 감시 주기와 무관하고, 주기가 정하는 것은 **발견 지연**뿐이다(runbook §9.7 이 그 수를 적는다).
 *
 * **인증 판정이 이 class 에 없다.** 기본 거부 필터의 허용 목록이 이 경로를 통과시키므로
 * ([RequestAuthenticationFilter] 의 `OPEN_ROUTES`) 여기서 주체를 묻지 않는다 — 물으면 허용
 * 목록과 controller 두 자리가 같은 사실을 말하고, 그 둘은 갈린다. 열리는 범위가 **경로 하나**
 * 라는 것은 그 목록의 집합 등식 test 와 무인증 200 집합 test 가 든다.
 *
 * 응답에 `no-store` 를 싣는다 — 중간 캐시가 낡은 판정을 되돌려 주면 밖의 감시가 과거를 보고,
 * 정지를 「아직 괜찮다」로 읽는다.
 */
@RestController
@RequestMapping(PublicRoutes.DATA_FRESHNESS)
class PublicDataFreshnessController(
    private val freshness: ReadDataFreshnessUseCase,
) {
    @GetMapping
    fun read(): ResponseEntity<PublicDataFreshnessResponse> =
        ResponseEntity
            .ok()
            .cacheControl(CacheControl.noStore())
            .body(PublicDataFreshnessResponse.from(freshness.read()))
}

/**
 * 공개 응답(M17/17M D-1) — **칸 하나**이고 그 안이 깊이 1 객체 배열이다.
 *
 * **[DataFreshnessResponse] 를 재사용하지 않는다**(D-10). 오늘 두 투영이 같은 두 칸을 내므로
 * 사본처럼 보이지만, 그 재사용은 **이 slice 의 가장 조용한 우회**다: 인증 표면의 DTO 는 늘어날
 * 예정이고(그 KDoc 이 「원천이 생기는 날(M17/17D) 시각 칸이 더해지고 … **additive 다**」라고
 * 적는다) 같은 DTO 를 쓰면 그날 **공개 응답이 함께 늘면서 아무 게이트도 붉지 않는다.**
 * 투영을 따로 두면 그 변경이 이 파일을 지나야 하고, 지나지 않으면 공개 칸은 그대로다.
 *
 * 공유하는 것은 **원천**(use case 의 결과)이고 **wire 꼴이 아니다** — 계약의 「원천을 둘로
 * 만들지 않는다」가 요구하는 것이 앞의 것이다.
 *
 * **`data` 가 아니다.** 자동 생성 `equals` 는 칸마다 `Intrinsics.areEqual` 을 내고, 이 패키지는
 * 그 심볼을 허용 목록으로만 통과시킨다([ConstantTimeComparisonStructureTest]) — 등재는 **class
 * 단위**라 이 class 안의 모든 비교를 한꺼번에 열어 준다. 어느 칸도 비교할 일이 없으므로(직렬화는
 * getter 로 한다) 비교를 **없앤다**: 열어 두고 「비밀이 없다」고 적는 쪽보다 좁다.
 */
class PublicDataFreshnessResponse(
    val branches: List<PublicBranchFreshnessResponse>,
) {
    companion object {
        fun from(view: DataFreshness): PublicDataFreshnessResponse =
            PublicDataFreshnessResponse(branches = view.branches.map(PublicBranchFreshnessResponse::from))
    }
}

/**
 * 갈래 한 줄 — **이름과 판정 둘**이고 그 밖 0 이다(「열린 결정」 6 의 공개 동의 범위).
 *
 * 싣지 않는 것과 그 사유: **날짜·시각**(운영 리듬이 밖으로 나가고, 밖에서 다시 재는 길이
 * 열린다) · **건수**(수집량은 동의 밖이다) · **판정 부재 사유**(그 어휘는 화면의 문면이고
 * 감시자는 `NOT_JUDGED` 하나로 족하다) · **계정·공고 식별자·오류 문면·판 식별자**(계약이
 * 이름으로 금한다).
 *
 * 판정은 네 값을 **접지 않는다** — 감시자가 「낡았다」와 「아직 수집되지 않았다」를 가르고
 * 「재지 않는 갈래」를 조용히 지나가려면 그 셋이 서로 달라야 한다.
 *
 * [PublicDataFreshnessResponse] 와 같은 이유로 `data` 가 아니다.
 */
class PublicBranchFreshnessResponse(
    val branch: String,
    val verdict: String,
) {
    companion object {
        fun from(branch: BranchFreshness): PublicBranchFreshnessResponse =
            PublicBranchFreshnessResponse(branch = branch.branch.name, verdict = branch.verdict.name)
    }
}

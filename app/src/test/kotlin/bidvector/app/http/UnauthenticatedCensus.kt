package bidvector.app.http

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

/**
 * 무인증 전수 단언의 **공유 꼴**(M17/17M). 이 저장소에는 전수 자리가 **셋**이고
 * ([OperatorAuthenticationTest] test 조립 · [ProductionAssemblyAuthAuditTest] production 조립 ·
 * [BrowserSessionAuthenticationTest] 브라우저 세션) 앞의 둘이 **같은 축을 같은 꼴로** 잰다.
 * 그 꼴을 두 자리에 베껴 두면 중복 래칫이 붉고(실측: `app` 132 → 133), 더 나쁜 것은 다음 공개
 * 경로가 생기는 날 **한 자리만 고쳐도 조용히 통과**한다는 것이다. 그래서 꼴은 여기 한 번만 둔다.
 *
 * **자리를 줄인 것이 아니다.** 셋이 따로 서는 값은 **조립이 다르다**는 데 있다(test 조립 ·
 * `main()` 과 같은 production 조립 · 브라우저 세션). 같은 것은 그 조립들에 대고 묻는 **주장**이고,
 * 주장을 한 자리에 두는 것이 베끼는 것보다 좁다. 세 번째 자리는 method+path **쌍** 축이라 이
 * 함수를 쓰지 않는다.
 */
internal fun registeredPathPatterns(handlerMapping: RequestMappingHandlerMapping): Set<String> =
    handlerMapping.handlerMethods.keys
        .mapNotNull { it.pathPatternsCondition }
        .flatMap { it.patterns }
        // 경로 변수를 가진 매핑이 있다(`/{sessionId}`). 패턴 문자열을 그대로 URL 로 쓰면
        // RestTemplate 이 그것을 **템플릿**으로 보고 확장에 실패한다 — 고정 값으로 치환해 구체
        // 경로를 만든다(어느 세션도 가리키지 않는다: 인증 경계만 잰다).
        .map { it.patternString.replace(PATH_VARIABLE_PATTERN, "auth-probe") }
        .toSet()

/**
 * 무인증 전수를 **두 축**으로 판정한다. probe 는 경로 하나를 **자격증명 없이** GET 해 상태 코드를
 * 내는 것이고, 조립마다 다르므로 호출자가 준다.
 *
 * **[openPaths] 에 기본값을 두지 않는다**(Codex r1 ①) — 공개 투영이 열렸는지는 **조립의 속성**이
 * 정하므로(`bidvector.public-freshness.enabled`), 자리마다 「이 조립에서 열린 것은 무엇인가」를
 * 말해야 한다. 기본값을 두면 속성이 꺼진 조립에서 그 기본값이 조용히 거짓이 된다.
 *
 * **「401 이 아니면 통과」로 넓히지 않는다.** ① 무인증 200 집합이 [openPaths] 와 **같다**(새
 * 무인증 200 이 생기면 붉고, 열린 경로가 매핑에서 빠지면 왼쪽이 비어 **역방향으로도** 붉는다)
 * ② 401 아닌 집합이 같은 집합과 같다(403·500 처럼 느슨해진 값도 붉는다).
 *
 * `/error` 를 따로 단언하는 이유(D-6A1-21 ①): [shouldNotBeEmpty] 만으로는 Boot 자동 구성
 * `/error` 가 이 기계 전수에 **들어오는지**를 확인하지 못한다 — Boot 판이 바뀌어 그것이
 * `handlerMethods` 밖으로 나가는 날 이 test 가 조용히 그 사실을 놓치지 않게 한다.
 */
internal fun assertUnauthenticatedCensus(
    paths: Set<String>,
    openPaths: Set<String>,
    probe: (String) -> Int,
) {
    paths.shouldNotBeEmpty()
    paths shouldContain "/error"

    val statuses = paths.associateWith(probe)

    statuses.filterValues { it == 200 }.keys shouldBe openPaths
    statuses.filterValues { it != 401 }.keys shouldBe openPaths
}

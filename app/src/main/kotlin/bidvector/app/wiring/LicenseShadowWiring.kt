package bidvector.app.wiring

import bidvector.adapters.requirement.LicenseShadowRecorder
import bidvector.app.evaluation.LICENSE_SHADOW_RECORD_FAILED_LINE
import bidvector.app.evaluation.licenseShadowLineFor
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 가려진 면허 판정의 **로그 한 줄 출구**(M17/17I D-12) — 이 배선이 만드는 것은 그 출구뿐이다.
 *
 * **왜 평가 조립이 아니라 자기 파일인가**: 로거를 쓰는 자리는 등재된 집합이고(`app.logging.
 * allowed-users`), 그 등재의 뜻은 「줄을 내는 자리를 세어 둔다」다. 평가 조립(`EvaluationWiring`)
 * 은 포트 여덟을 내는 자리라 그 자리에 로거가 들어오면 등재의 뜻이 「조립이면 로그해도 된다」로
 * 넓어진다. 출구를 자기 class 로 떼면 등재가 여전히 **출구의 목록**이다.
 *
 * 줄의 내용과 **상한**은 [licenseShadowLineFor] 하나가 정한다 — 이 class 는 값을 조립하지 않고
 * 세는 일만 한다. 세는 자리가 bean 안인 이유: 상한은 **process 하나**의 것이고(이 bean 은
 * singleton 이다) 포트를 받는 소비자 모두가 같은 누계를 지나야 한다.
 *
 * **기록이 실패하면 그 사실도 여기서 말한다**(cr r2 N-3). 어댑터의 격리(`recordIsolated`)는 심사
 * 경로를 살리는 일만 하고 로거를 갖지 않으므로, 넘긴 책임이 실제로 서는 자리가 이 출구다 — 줄은
 * [LICENSE_SHADOW_RECORD_FAILED_LINE] 이 정하고 process 당 한 번만 나간다.
 */
@Configuration
open class LicenseShadowWiring {
    @Bean
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    open fun licenseShadowRecorder(): LicenseShadowRecorder {
        val logger = LoggerFactory.getLogger(LicenseShadowWiring::class.java)
        val diverged = Divergences()
        val failure = FirstFailure()
        return LicenseShadowRecorder { noticeId, verdict ->
            try {
                licenseShadowLineFor(diverged.next(), noticeId, verdict)?.let(logger::info)
            } catch (broken: Exception) {
                // **말하는 자리가 여기다**(cr r2 N-3) — 어댑터의 격리는 심사 경로를 살릴 뿐이고
                // 로거를 가진 층은 이 출구다. 다시 던지지 않는다: 이 람다를 부르는 것이 심사 경로다.
                // 잡은 값에서 **아무것도 꺼내지 않는** 사유는 줄 함수의 KDoc 에 있다(타입 이름도
                // 리플렉션이고, 그 census 게이트의 쌍 목록은 이 slice 의 in_scope 밖이다).
                failure.sayOnce { logger.warn(LICENSE_SHADOW_RECORD_FAILED_LINE) }
            }
        }
    }

    /**
     * 갈림의 누계 — 요청 경로 여럿이 같은 포트를 지나므로 **센 수가 겹치면 안 된다**(겹치면 상한
     * 판정이 흔들린다).
     *
     * `java.util.concurrent.atomic` 을 쓰지 않는다 — 그 패키지는 app 모듈의 **바깥 참조 허용 집합
     * 밖**이고(게이트가 두 방향 등식으로 잰다 · 실측 RED), 한 자리의 편의를 위해 모듈 전체의 허용을
     * 넓히면 다음 사람은 그 허용을 **이미 열린 문**으로 본다. 자물쇠 하나로 족한 사유는 형제 선례와
     * 같다(`SignUpThrottle` — 임계 구역이 짧으면 `synchronized` 로 족하다). 여기 임계 구역은 증가
     * 한 줄이고, 불리는 것은 **갈린 공고**뿐이다.
     *
     * 중첩 class 인 것도 뜻이 있다 — 최상위로 올리면 조립 면제 목록의 **또 한 칸**이 되고, 이 값은
     * 이 bean 하나의 상태다.
     */
    private class Divergences {
        private var count = 0L

        fun next(): Long =
            synchronized(this) {
                count += 1
                count
            }
    }

    /**
     * 실패 줄의 **일회 발화**(cr r2 N-3) — 실패는 이 출구의 성질이라 한 번이면 족하고, 갈림마다
     * 내면 실패한 출구가 로그를 메운다. 누계와 자리를 나눈 이유는 둘이 세는 것이 다르기 때문이다
     * (갈림 수 ↔ 「이미 말했는가」). [Divergences] 와 같이 중첩인 사유도 같다.
     */
    private class FirstFailure {
        private var said = false

        fun sayOnce(say: () -> Unit) {
            val first =
                synchronized(this) {
                    if (said) {
                        false
                    } else {
                        said = true
                        true
                    }
                }
            if (first) say()
        }
    }
}

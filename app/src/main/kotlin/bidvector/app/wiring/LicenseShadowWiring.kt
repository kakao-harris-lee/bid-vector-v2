package bidvector.app.wiring

import bidvector.adapters.requirement.LicenseShadowRecorder
import bidvector.app.evaluation.licenseShadowLine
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
 * 줄의 내용은 [licenseShadowLine] 하나가 정한다 — 이 class 는 값을 조립하지 않는다.
 */
@Configuration
open class LicenseShadowWiring {
    @Bean
    open fun licenseShadowRecorder(): LicenseShadowRecorder {
        val logger = LoggerFactory.getLogger(LicenseShadowWiring::class.java)
        return LicenseShadowRecorder { _, noticeId, verdict -> logger.info(licenseShadowLine(noticeId, verdict)) }
    }
}

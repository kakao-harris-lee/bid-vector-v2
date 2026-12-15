package bidvector.app.wiring

import bidvector.adapters.ml.MlShadowHandle
import bidvector.adapters.ml.UnavailableMlAnalysis
import bidvector.app.TEST_NOTICE_URL_HOSTS
import bidvector.procurement.AllowedNoticeUrlHosts
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.postgresql.ds.PGSimpleDataSource
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.time.Instant
import java.util.function.Supplier
import javax.sql.DataSource

/**
 * shadow 배선의 **조립 축**(M16/16C D-16C-3) — 「기본 꺼짐」과 「켰는데 주소가 없으면 기동 실패」.
 *
 * `EvaluationCommitWiringTest` 의 부팅 관용구를 그대로 쓴다(사본이 아니라 같은 꼴) — `DataSource`
 * 는 **연결하지 않는** `PGSimpleDataSource` 다. 이 축이 재는 것은 빈의 존재이고 질의가 아니다.
 *
 * **켜짐의 조립도 여기서 잰다**(계약 갱신 ③ 이 전송 구현을 들인 뒤) — 손잡이 빈이 선다. 채널은
 * 게으르게 연결하므로 서빙 없는 주소로도 서고, 이 자리가 재는 것은 연결이 아니라 조립이다. 켜짐의
 * **거동** 증인은 adapters 쪽(`ShadowRecordingMlAnalysisTest`·`JdbcMlShadowRecordStoreTest`)과
 * 운반 쪽(`ShadowCommitRunCarriageTest`)이 든다.
 */
class MlShadowWiringTest {
    @Test
    fun `설정이 없으면 shadow 빈이 없다 — 기본 꺼짐`() {
        withBoot { context, failure ->
            failure shouldBe null
            context.getBeanNamesForType(MlShadowHandle::class.java).toList().shouldBeEmpty()
        }
    }

    @Test
    fun `꺼짐이면 주소가 있어도 빈이 서지 않는다`() {
        withBoot("bidvector.ml.shadow.enabled=false", "bidvector.ml.shadow.address=127.0.0.1:50051") {
            context,
            failure,
            ->
            failure shouldBe null
            context.getBeanNamesForType(MlShadowHandle::class.java).toList().shouldBeEmpty()
        }
    }

    /**
     * **켜짐의 조립 축**(계약 갱신 ③ 이 전송 구현을 들인 뒤에 설 수 있게 된 자리). 채널은 **게으르게**
     * 연결하므로 서빙이 없는 주소로도 빈이 선다 — 이 test 가 재는 것은 「조립이 서는가」이고 연결이
     * 아니다. 전송 구현이 classpath 에 없으면 이 자리에서 provider 부재로 죽는다(그것이 계약 갱신 ③
     * 이 받은 구멍이다).
     */
    @Test
    fun `켜고 주소를 주면 손잡이 빈이 하나 선다`() {
        withBoot(
            "bidvector.ml.shadow.enabled=true",
            "bidvector.ml.shadow.address=127.0.0.1:50051",
        ) { context, failure ->
            failure shouldBe null
            context.getBeanNamesForType(MlShadowHandle::class.java).toList().size shouldBe 1
        }
    }

    /**
     * 주소를 지어내지 않는다 — 지어내면 어디에도 닿지 않는 호출이 후보마다 타임아웃을 치르고,
     * 그 run 은 「shadow 가 전부 미가용」으로 끝나면서 설정 실수와 서빙 장애가 구별되지 않는다.
     */
    @Test
    fun `켰는데 주소가 없으면 기동에 실패한다`() {
        withBoot("bidvector.ml.shadow.enabled=true") { _, failure ->
            causeMessages(failure) shouldContain "bidvector.ml.shadow.address"
        }
    }

    @Test
    fun `주소가 공백이면 기동에 실패한다 — 빈 문자열을 주소로 받지 않는다`() {
        withBoot("bidvector.ml.shadow.enabled=true", "bidvector.ml.shadow.address=  ") { _, failure ->
            causeMessages(failure) shouldContain "bidvector.ml.shadow.address"
        }
    }

    /**
     * **안쪽과 판정 경로의 빈이 같은 선택인가**(r1 cr A-M1). 래퍼가 안쪽을 인자로 받지 않는 것은
     * 우회 ⓑ 의 처방이고 옳다 — 다만 그 선택(`ShadowRecordingMlAnalysis` 안의 자리지킴)과 이 빈의
     * 선택이 **같은 타입**이라는 사실이 어디서도 측정되지 않았다. 16F 뒤에 누가 이 빈을 실 분석으로
     * 바꾸면 HTTP 경로는 새 분석을, shadow 가 켜진 커밋 run 은 **조용히 자리지킴**을 쓴다 — D-16C-1 의
     * 뜻이 그날 「판정이 옛 답으로 고정된다」로 바뀌는데 붉어지는 자리가 없었다.
     *
     * 이 줄이 깨지는 날 **shadow 의 안쪽 고정을 다시 결정해야 한다**. 그 결정을 강제하는 것이 이
     * test 의 일이고, 래퍼 쪽의 값 등식(`ShadowRecordingMlAnalysisTest`)이 나머지 절반을 잰다.
     */
    @Test
    fun `판정 경로가 받는 빈은 shadow 가 안쪽으로 고정한 그 타입이다`() {
        EvaluationWiring().mlAnalysisPort()::class shouldBe UnavailableMlAnalysis::class
    }

    private fun <T> withBoot(
        vararg properties: String,
        block: (AnnotationConfigApplicationContext, Throwable?) -> T,
    ): T {
        val context = AnnotationConfigApplicationContext()
        TestPropertyValues.of(*properties).applyTo(context)
        context.register(MlShadowWiring::class.java)
        context.registerBean(DataSource::class.java, Supplier { PGSimpleDataSource() })
        context.registerBean(Clock::class.java, Supplier { Clock { NOW } })
        context.registerBean(AllowedNoticeUrlHosts::class.java, Supplier { TEST_NOTICE_URL_HOSTS })
        val failure =
            try {
                context.refresh()
                null
            } catch (
                @Suppress("TooGenericExceptionCaught") thrown: Exception,
            ) {
                thrown
            }
        return try {
            block(context, failure)
        } finally {
            context.close()
        }
    }

    /**
     * 사유는 **원인 사슬 전체**에서 찾는다 — Spring 이 바인딩 실패를 여러 겹으로 감싸므로 바깥
     * 예외의 `toString()` 만 보면 그 문면이 거기 있는지가 Spring 판에 달린다(그 의존은 이 단언이
     * 재려는 것이 아니다).
     */
    private fun causeMessages(failure: Throwable?): String {
        val messages = mutableListOf<String>()
        var current = failure
        while (current != null && messages.size < CAUSE_DEPTH_BOUND) {
            messages += current.message.orEmpty()
            current = current.cause
        }
        return messages.joinToString(" | ")
    }

    private companion object {
        val NOW: Instant = Instant.parse("2026-11-29T00:00:00Z")

        /** 순환 원인 사슬에서 멈추기 위한 상한 — 깊이 자체는 이 단언의 축이 아니다. */
        const val CAUSE_DEPTH_BOUND = 20
    }
}

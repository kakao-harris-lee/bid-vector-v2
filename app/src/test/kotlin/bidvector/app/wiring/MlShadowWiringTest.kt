package bidvector.app.wiring

import bidvector.adapters.ml.MlShadowHandle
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
 * **켜짐의 happy path 는 여기서 재지 않는다** — 채널을 실제로 짓는 자리이고 그 전송 구현
 * (`grpc-netty-shaded`)이 app 모듈의 classpath 에 없다. 그 의존의 처분은 계약 밖이라 보고 대상이고
 * (`reports/evidence/m16/16c/commands.md` 「알려진 제한」), 켜짐의 거동 증인은 adapters 쪽
 * (`ShadowRecordingMlAnalysisTest` · `JdbcMlShadowRecordStoreTest`)이 든다.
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

    private fun <T> withBoot(
        vararg properties: String,
        block: (AnnotationConfigApplicationContext, Throwable?) -> T,
    ): T {
        val context = AnnotationConfigApplicationContext()
        TestPropertyValues.of(*properties).applyTo(context)
        context.register(MlShadowWiring::class.java)
        context.registerBean(DataSource::class.java, Supplier { PGSimpleDataSource() })
        context.registerBean(Clock::class.java, Supplier { Clock { NOW } })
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

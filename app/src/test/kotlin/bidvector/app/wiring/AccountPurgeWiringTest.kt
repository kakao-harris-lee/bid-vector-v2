package bidvector.app.wiring

import bidvector.app.retention.AccountPurgeRunner
import bidvector.workflow.retention.ACCOUNT_PURGE_MAX_PER_RUN
import bidvector.workflow.retention.ACCOUNT_PURGE_WINDOW
import bidvector.workflow.retention.PurgeClosedAccounts
import bidvector.workflow.strategy.Clock
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.test.util.TestPropertyValues
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.time.Instant
import java.util.function.Supplier

/**
 * 탈퇴 파기 배선(M17/17E) — `RetentionWiring` 과 **같은 모양의 test** 이고 같은 축을 잰다.
 *
 * **이 파일이 있는 이유**: 컴파일은 `@Bean` 함수가 사라져도 초록이다. 이 라운드에 사본을 걷다가
 * 러너 빈을 실수로 함께 지웠고 컴파일은 아무 말도 하지 않았다(detekt 가 우연히 잡았다). 그런
 * 삭제가 운영에 가면 **파기 레인이 영영 뜨지 않고 아무도 울지 않는다** — 돌지 않은 service 는
 * 실패하지 않기 때문이다. 그 자리를 거동으로 잠근다.
 *
 * 재는 것 셋: ⓐ 기본은 **꺼짐** ⓑ `mode=once` 에서 러너가 **실제로 뜬다** ⓒ 켜져도 컨텍스트의
 * `ApplicationRunner` 는 **그 하나뿐**이고 파기 능력·소유자 연결은 빈으로 없다.
 */
class AccountPurgeWiringTest {
    private fun boot(vararg properties: String): AnnotationConfigApplicationContext {
        val context = AnnotationConfigApplicationContext()
        TestPropertyValues.of(*properties).applyTo(context)
        context.register(AccountPurgeWiring::class.java)
        context.registerBean(Clock::class.java, Supplier { Clock { Instant.EPOCH } })
        context.registerBean(
            PersistenceProperties::class.java,
            // 연결하지 않는다 — 배선은 조립만 하고 질의는 러너가 refresh 뒤에 돌린다.
            Supplier { PersistenceProperties("jdbc:postgresql://127.0.0.1:1/none", "none", "none") },
        )
        context.refresh()
        return context
    }

    @Test
    fun `mode 가 없으면 러너 빈이 없다 — 출하 조립의 기본은 파기가 꺼진 상태다`() {
        boot().use { context ->
            context
                .getBeanNamesForType(ApplicationRunner::class.java)
                .toList()
                .shouldBeEmpty()
        }
    }

    @Test
    fun `mode 가 다른 값이면 러너 빈이 없다`() {
        boot("bidvector.purge.mode=dry-run").use { context ->
            context
                .getBeanNamesForType(ApplicationRunner::class.java)
                .toList()
                .shouldBeEmpty()
        }
    }

    /**
     * **러너가 실제로 뜬다** — 이 단언이 `@Bean` 삭제를 잡는 자리다. 창과 상한도 **실제로**
     * 센다(r1 vr F-9: 앞 판은 제목만 창을 말하고 단언은 창을 보지 않았다). 조립을 지난 그 한
     * 벌의 값이어야 로그가 말하는 창과 실제 cutoff 가 갈리지 않는다.
     */
    @Test
    fun `mode 가 once 면 파기 러너가 뜨고 창과 상한은 정책 값 한 벌이다`() {
        boot("bidvector.purge.mode=once").use { context ->
            val runner = context.getBean(AccountPurgeRunner::class.java)
            runner shouldNotBe null
            runner.purge.window shouldBe ACCOUNT_PURGE_WINDOW
            runner.purge.maxPerRun shouldBe ACCOUNT_PURGE_MAX_PER_RUN
            context.getBeanNamesForType(ApplicationRunner::class.java).toList().size shouldBe 1
        }
    }

    /**
     * **상한은 그 run 에 한해 명시로 올린다**(제동의 설계). 바로 위 test 가 기본값을 재므로 둘이
     * 쌍이고, 「언제나 정책 값」과 「언제나 설정 값」이 함께 배제된다.
     */
    @Test
    fun `운영자가 명시한 상한이 조립을 지난다`() {
        boot("bidvector.purge.mode=once", "bidvector.purge.max-accounts=9").use { context ->
            context.getBean(AccountPurgeRunner::class.java).purge.maxPerRun shouldBe 9
        }
    }

    /**
     * 켜져도 **빈은 러너 하나**다 — 파기 use case 도 소유자 연결도 컨텍스트에 없다. 다른 빈이
     * 「계정 소유 행 전수를 지우는 능력」을 주입받을 자리가 없다는 것이 이 배선의 계약이다.
     */
    @Test
    fun `켜져도 파기 능력과 소유자 연결은 빈으로 없다`() {
        boot("bidvector.purge.mode=once").use { context ->
            context
                .getBeanNamesForType(PurgeClosedAccounts::class.java)
                .toList()
                .shouldBeEmpty()
            context
                .getBeanNamesForType(javax.sql.DataSource::class.java)
                .toList()
                .shouldBeEmpty()
        }
    }

    /** 창은 정책 데이터 한 자리다 — 이 수가 runbook·화면 문면과 같은 값이어야 한다. */
    @Test
    fun `파기 창은 하루다`() {
        ACCOUNT_PURGE_WINDOW.toDays() shouldBe 1
    }
}

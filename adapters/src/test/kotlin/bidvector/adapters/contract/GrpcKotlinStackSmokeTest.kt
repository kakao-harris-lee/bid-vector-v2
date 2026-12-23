package bidvector.adapters.contract

import io.grpc.CallOptions
import io.grpc.Channel
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.kotlin.AbstractCoroutineStub
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * §4b 스모크(런타임) — `_workspace/m2-prep/02_grpc_stack_compat.md` 위험 ① — grpc-kotlin-stub
 * 1.5.0 의 POM 은 `grpc-stub:1.62.2`(22 마이너 하위)를 선언하고, grpc-bom 이 그 가족을 **한 판으로**
 * 끌어올려 정렬한다(scope.md D-2A-0). 컴파일+protoc 플러그인 해석·실행 스모크는
 * `ml-contract/build.gradle.kts` 커밋이 이미 냈다 — 여기서는 **해석된 판** 위에서 런타임이 깨지지
 * 않는지(`NoSuchMethodError`·`AbstractMethodError` 없음) 잰다.
 *
 * **판 숫자를 이름에 적지 않는다**(chore 2026-12-24): 이 test 가 도는 판을 정하는 것은 카탈로그가
 * 아니라 **이 모듈의 해석**이다. 여기에는 같은 grpc-bom 이 둘 걸리고(카탈로그 1.84.0 · Boot 의 BOM 이
 * `grpc-java.version` 으로 `import` 하는 것 — 4.1.4 에서 1.84.1) 높은 쪽이 이겨 test 런타임은 1.84.1 이다.
 *
 * **이 스모크는 가족이 한 판으로 모였는지 재지 않는다**: 아래 단언이 보는 것은 touch 하는 클래스의
 * 시그니처가 맞물리는가뿐이라, 좌표 하나만 내린 갈린 가족에서도 초록이다(실측). 정렬은 선언 쪽
 * (grpc-bom)이 지고 이 test 는 그 결과가 **적재 가능한지**를 진다.
 *
 * 2A 의 `.proto` 는 아직 `service` 가 없어(2B 몫) 생성 코루틴 stub 이 없다 — 대신
 * `AbstractCoroutineStub`(grpc-kotlin) 을 최소 서브클래싱해 해석된 grpc-java 의
 * `Channel`/`CallOptions`/`AbstractStub` 위에서 실제로 인스턴스화·재구성되는지 확인한다.
 */
class GrpcKotlinStackSmokeTest {
    private class SmokeStub(
        channel: Channel,
        callOptions: CallOptions = CallOptions.DEFAULT,
    ) : AbstractCoroutineStub<SmokeStub>(channel, callOptions) {
        override fun build(
            channel: Channel,
            callOptions: CallOptions,
        ): SmokeStub = SmokeStub(channel, callOptions)
    }

    @Test
    fun `grpc-kotlin-stub 이 해석된 grpc-java 채널 위에서 인스턴스화·재구성된다`() {
        val serverName = "bidvector-2a-smoke-${System.nanoTime()}"
        val server =
            InProcessServerBuilder
                .forName(serverName)
                .directExecutor()
                .build()
                .start()
        val channel = InProcessChannelBuilder.forName(serverName).directExecutor().build()
        try {
            val stub = SmokeStub(channel)
            stub.channel shouldBe channel

            // AbstractStub#withDeadlineAfter 가 build(Channel, CallOptions) 를 통해 새 인스턴스를
            // 낸다 — grpc-kotlin 서브클래스의 build() 가 해석된 grpc-java 의 추상 메서드 시그니처와
            // 실제로 맞물리는지(리플렉션이 아니라 실제 호출로) 확인한다.
            val withDeadline = stub.withDeadlineAfter(5, TimeUnit.SECONDS)
            (withDeadline !== stub) shouldBe true
            withDeadline.channel shouldBe channel
        } finally {
            channel.shutdownNow()
            server.shutdownNow()
            channel.awaitTermination(5, TimeUnit.SECONDS)
            server.awaitTermination(5, TimeUnit.SECONDS)
        }
    }
}

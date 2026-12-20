package bidvector.adapters.notificationinbox

import bidvector.procurement.NoticeStatus
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldContainExactly
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

/**
 * M19/19D — **훑기 문장에 공고 상태 글자의 축어가 없다**(D-5 · D-6). 형제 관례는
 * `NotificationInboxSqlPolicyTest`(알림 종류·투찰 종류 축)이고 이 class 는 **상태 축**을 진다.
 *
 * 왜 이 진단이 필요한가: 상태 어휘의 정본은 공고를 쓰는 자리의 enum 하나이고(`NoticeStatus`),
 * 그 글자를 SQL 문장에 적어 두면 어휘가 바뀔 때 **컴파일이 막아 주지 않는다**. 거동 test 는 그
 * 사본이 지금 값과 같은 동안 전부 초록이다 — 잃는 것은 거동이 아니라 「어휘가 움직이면 함께
 * 움직인다」는 성질이고, 그것은 평상 거동으로 보이지 않는다.
 *
 * **하중은 이 진단이 아니다.** 상태 축의 거동은 `NoticeCancelSweepCandidatesTest` 의 「공고 상태
 * 전수 가운데 취소에서만 취소 사실이 선다」가 진다(도메인 열거 전수 × 실 DB). 여기서 이름 붙이는
 * 것은 축어를 적는 **가장 흔한 꼴** 하나다 — 그래서 양성·음성 대조를 같은 자리에 둔다.
 *
 * 쪼개 이어 붙인 리터럴(`'Cancel' || 'led'`)이나 `LIKE` 꼴은 이 진단을 **지나간다**(검증 레인 실측).
 * 그것이 결함이 아닌 이유는 그 꼴도 **거동**을 바꾸지 못하기 때문이다 — 바꾸면 위 전수 test 가
 * 붉는다. 문자열 꼴을 더 열거하는 쪽으로 진단을 넓히지 않는 것은 그 열거가 다음 꼴에서 다시
 * 열리기 때문이다(형제 class 가 같은 사유로 축을 거동으로 옮겼다).
 */
internal class NotificationSweepSqlPolicyTest {
    private val statements: Map<String, String> =
        NotificationSweepSql::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .associate { field ->
                field.isAccessible = true
                field.name to (field.get(null) as String)
            }

    /**
     * **모집단에 그 문장이 실제로 있다**(형제 class 의 cr M-2 와 같은 사유). `Modifier.isStatic` 은
     * `const val` 만 집으므로 `SELECT_SWEEP_CANDIDATES` 를 `val` 로 바꾸는 평범한 리팩터가 그
     * 문장을 모집단에서 **지운다** — 그때 「비어 있지 않다」만 보면 남은 상수 때문에 초록이다.
     */
    @Test
    fun `훑기 문장이 모집단에 있다 — 반사가 조용히 빠뜨리지 않는다`() {
        statements.keys shouldContainAll listOf("SELECT_SWEEP_CANDIDATES")
    }

    @Test
    fun `훑기 문장 전수에 공고 상태 글자 축어가 없다 — 진단`() {
        leakedStatusesIn(statements).shouldBeEmpty()
    }

    /**
     * 양성·음성 대조 — 술어가 실제로 상태 이름을 집고, **부분 문자열로는 걸리지 않는다**
     * (`CancelledByAgency` 는 다른 낱말이다). 단어 경계로 보는 것은 형제 class 와 같은 꼴이다.
     */
    @Test
    fun `상태 글자를 담은 문장은 진단에 걸리고 부분 문자열은 걸리지 않는다 — 양성·음성 대조`() {
        val planted = "… WHERE n.status = '${NoticeStatus.Cancelled.name}' …"

        leakedStatusesIn(mapOf("PLANTED" to planted)) shouldContainExactly
            listOf("PLANTED" to NoticeStatus.Cancelled)
        leakedStatusesIn(mapOf("SUFFIXED" to "… n.status = 'CancelledByAgency' …")).shouldBeEmpty()
    }

    private fun leakedStatusesIn(statements: Map<String, String>): List<Pair<String, NoticeStatus>> =
        statements.flatMap { (name, sql) ->
            NoticeStatus.entries
                .filter { Regex("\\b${it.name}\\b").containsMatchIn(sql) }
                .map { name to it }
        }
}

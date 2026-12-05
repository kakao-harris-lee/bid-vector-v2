package bidvector.adapters.koneps

import bidvector.procurement.AttemptHistory
import bidvector.procurement.AttemptKind
import bidvector.procurement.AttemptLedger
import bidvector.procurement.BudgetLimit
import bidvector.procurement.COLLECTION_BUDGET_ZONE
import bidvector.procurement.CollectionAttempt
import bidvector.procurement.SourceEndpoint
import bidvector.procurement.dayStartOf
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

private val LIST_CALL = KonepsCallContext(SourceEndpoint.OPENING_RESULT_LIST)
private val TIMEOUT: Duration = Duration.ofSeconds(1)

/** 닿지 않는 주소 — 전송은 실패하지만 **호출은 나갔다**(그것이 이 test 가 세는 것이다). */
private val UNREACHABLE: URI = URI.create("http://127.0.0.1:1/mock/getOpengResultListInfoCnstwk")

/**
 * D-6G-47 — 관문이 지는 계약 셋: 호출 **전에** 허가, 호출 **뒤 즉시** 한 줄, 거부는 **값**이다.
 *
 * 상한이 세 라운드 동안 조금씩만 닫힌 이유는 세는 자리가 여럿이어서다. 여기서 재는 것은 「관문
 * 하나가 전부 센다」이고, 그 하나가 틀리면 다른 어디에도 보정이 없다.
 */
class KonepsCallGateTest {
    /**
     * 이 test 는 **관문을 지난 호출마다** 한 벌이 남는 것만 잰다 — `send` 를 세 번 직접 부른다.
     * 「재시도가 관문을 지난다」는 여기서 서지 않는다(retry 는 `fetchPageResilient` 에 있다):
     * 그것을 잠그는 것은 E2E 의 `재시도로 나간 호출도 시도 원장에 실린다` 하나다(cr r4 L-2 —
     * 앞 이름이 여기서 재지 않는 성질을 주장했다).
     */
    @Test
    fun `관문을 지난 호출마다 의도 한 줄과 결말 한 줄이 남는다`() {
        val ledger = RecordingAttemptLedger()
        val gate = testCallGate(ledger = ledger)

        repeat(3) { gate.send(LIST_CALL, UNREACHABLE, TIMEOUT) }

        ledger.appended shouldHaveSizeOf 6
        // 의도 줄은 호출 **전에** 적힌다 — 그 사이에 죽어도 다음 기동의 상한이 되감기지 않는다.
        ledger.appended.filterIndexed { index, _ -> index % 2 == 0 }.all { it.kind == AttemptKind.PENDING } shouldBe
            true
        ledger.appended.filterIndexed { index, _ -> index % 2 == 1 }.all { it.kind == AttemptKind.HTTP } shouldBe true
        ledger.read().spend(Instant.EPOCH).total shouldBe 3
    }

    @Test
    fun `상한을 넘기면 보내지 않고 거부를 값으로 낸다`() {
        val ledger = RecordingAttemptLedger()
        val gate = testCallGate(perDay = 1, total = 1, ledger = ledger)

        gate.send(LIST_CALL, UNREACHABLE, TIMEOUT).shouldBeInstanceOf<KonepsGateOutcome.Sent>()
        val denied = gate.send(LIST_CALL, UNREACHABLE, TIMEOUT)

        denied.shouldBeInstanceOf<KonepsGateOutcome.Denied>().limit shouldBe BudgetLimit.TOTAL
        // 막힌 호출은 원장에 없다 — 나가지 않았으므로 「시도」가 아니다(나간 하나의 의도·결말 두 줄뿐).
        ledger.appended shouldHaveSizeOf 2
        ledger.read().spend(Instant.EPOCH).total shouldBe 1
    }

    /**
     * 하루의 경계는 **KST 자정**이다. 시계를 정오 근처에 두면 UTC 와 KST 의 날짜가 같아 이 회귀를
     * 잡지 못한다(vr H-2 KM4a 가 초록이던 이유) — 그래서 **KST 00:30**(= 전날 15:30Z)에 둔다.
     *
     * **주장이 바뀌었다**(M17/17I 수정 라운드 3 · Codex r2 high). 앞 판은 「하루가 바뀌어 새로
     * 찬다」를 쟀는데, 그 되돌림이 기간 경계에서 승인 상한을 넘기는 길이었다(`CollectionCallBudget`
     * 의 그 주석). 지금 원장은 **seed 된 날의 것**이라 날이 바뀌면 멈춘다 — 그래서 같은 probe 로
     * 재는 것이 거부다. 구역 축은 그대로 갈린다: 쓴 몫 0 · 일 상한 1 에서 KST 관문은 **날이 다르므로**
     * 거부하고, UTC 관문이라면 같은 날이라 **보낸다**.
     */
    @Test
    fun `일 상한의 하루는 KST 로 돈다 — 시계를 KST 자정 직후에 둔다`() {
        val justAfterKstMidnight = Instant.parse("2026-09-23T15:30:00Z")
        LocalDate.ofInstant(justAfterKstMidnight, COLLECTION_BUDGET_ZONE) shouldBe LocalDate.of(2026, 9, 24)
        // 같은 순간의 UTC 날짜는 하루 이르다 — 두 구역이 갈리는 자리다.
        LocalDate.ofInstant(justAfterKstMidnight, java.time.ZoneOffset.UTC) shouldBe LocalDate.of(2026, 9, 23)

        val ledger = RecordingAttemptLedger()
        val gate =
            testCallGate(
                perDay = 1,
                total = 10,
                now = justAfterKstMidnight,
                startDay = LocalDate.of(2026, 9, 23),
                alreadySpent = bidvector.procurement.CallSpend(total = 0, today = 0),
                ledger = ledger,
            )

        gate.send(LIST_CALL, UNREACHABLE, TIMEOUT).shouldBeInstanceOf<KonepsGateOutcome.Denied>().limit shouldBe
            BudgetLimit.DAILY
        // 멈춘 호출은 나가지 않았다 — 원장에 줄이 없다(「거부는 값이다」의 짝).
        ledger.appended shouldHaveSizeOf 0
    }

    /**
     * **간격 대기가 자정을 넘기면 보내지 않는다**(M17/17I 수정 라운드 4 · Codex r3 high).
     *
     * 허가와 전송 사이에 **벽시계가 흐르는 구간**이 하나 있다 — `awaitTurn()` 이다. 허가는 그 앞의
     * 날로 셌으므로, 대기가 자정을 넘으면 **어제의 몫으로 오늘의 호출**이 나간다. 그 호출은 원장에
     * 새 날의 줄로 남고(줄의 시각은 전송 시각이다), 다음 기동은 그 줄을 오늘치로 세므로 **같은 호출이
     * 두 날에 한 번씩** 계상된다 — 하루 합계가 승인 상한을 넘는 길이다.
     *
     * 재는 꼴: KST 23:59:58 에 첫 호출이 나가 간격 하한을 2 초 뒤로 민다. 둘째 호출의 대기가 그 2 초를
     * 태우면 전송 시각은 **다음 날 00:00:00** 이다. 관문은 그 시각을 다시 읽어 거부한다.
     */
    @Test
    fun `간격 대기가 자정을 넘기면 보내지 않는다`() {
        val justBeforeKstMidnight = Instant.parse("2026-09-23T14:59:58Z")
        LocalDate.ofInstant(justBeforeKstMidnight, COLLECTION_BUDGET_ZONE) shouldBe LocalDate.of(2026, 9, 23)
        var clock = justBeforeKstMidnight
        val interval = Duration.ofSeconds(2)
        val ledger = RecordingAttemptLedger()
        val gate =
            testCallGate(
                perDay = 10,
                total = 10,
                now = justBeforeKstMidnight,
                ledger = ledger,
                nowSource = { clock },
                // 기다림이 **벽시계를 민다** — 실제 `Thread.sleep` 이 하는 일을 값으로 둔 것이다.
                pacer = KonepsCallPacer(interval, { clock }, { waited -> clock = clock.plus(waited) }),
            )

        gate.send(LIST_CALL, UNREACHABLE, TIMEOUT).shouldBeInstanceOf<KonepsGateOutcome.Sent>()
        val afterMidnight = gate.send(LIST_CALL, UNREACHABLE, TIMEOUT)

        LocalDate.ofInstant(clock, COLLECTION_BUDGET_ZONE) shouldBe LocalDate.of(2026, 9, 24)
        afterMidnight.shouldBeInstanceOf<KonepsGateOutcome.Denied>().limit shouldBe BudgetLimit.DAILY
        // 나간 호출은 **첫 하나**뿐이다 — 둘째는 의도 줄조차 적히지 않는다(나가지 않았다).
        ledger.appended shouldHaveSizeOf 2
        ledger.read().spend(Instant.EPOCH).total shouldBe 1
    }

    /**
     * **선기록이 자정을 넘기면 보내지 않는다**(수정 라운드 5 · Codex r4 high).
     *
     * 위 test 의 확인은 간격 대기 **직후**에 있다. 그 뒤로도 벽시계가 흐르는 구간이 하나 더 있다 —
     * PENDING 줄의 **영속 쓰기**(파일 열기·fsync·잠금 대기)다. 그 구간이 자정을 넘기면 다시 「어제의
     * 몫으로 오늘의 호출」이 나가고, 그 호출의 결말 줄은 **새 날**로 적혀 다음 기동이 오늘치로 센다.
     *
     * 거부는 **쓴 뒤**다 — 적힌 의도 줄을 지우지 않는다. 보수적 방향은 「쓰지 않은 채 센다」이고
     * (관문 KDoc), 그 줄이 남아야 다음 기동의 상한이 되감기지 않는다. 남는 틈은 0 이 아니다(마지막
     * 확인과 소켓 쓰기 사이) — `OPEN-17I-GATE-SEND-INSTANT-RESIDUAL-GAP` 이 그 자리를 받는다.
     *
     * 두 열로 적는다: ① 이 run 의 **실제 전송 0** · ② 같은 상한에서 새 날의 run 이 **하나**를 보낸다
     * (합계 1 = 상한). 앞 판은 ①이 1 이어서 합계가 2 였다.
     */
    @Test
    fun `선기록이 자정을 넘기면 보내지 않는다 — 두 run 의 실제 전송 합계가 상한이다`() {
        val justBeforeKstMidnight = Instant.parse("2026-09-23T14:59:59Z")
        var clock = justBeforeKstMidnight
        val recorded = RecordingAttemptLedger()
        // 쓰기가 **벽시계를 민다** — 실제 fsync·잠금 대기가 하는 일을 값으로 둔 것이다.
        val slowLedger =
            object : AttemptLedger {
                override fun append(attempt: CollectionAttempt) {
                    recorded.append(attempt)
                    if (attempt.kind == AttemptKind.PENDING) clock = clock.plusSeconds(1)
                }

                override fun read(): AttemptHistory = recorded.read()
            }
        val gate =
            testCallGate(
                perDay = 1,
                total = 10,
                now = justBeforeKstMidnight,
                ledger = slowLedger,
                nowSource = { clock },
            )

        val denied = gate.send(LIST_CALL, UNREACHABLE, TIMEOUT)

        LocalDate.ofInstant(clock, COLLECTION_BUDGET_ZONE) shouldBe LocalDate.of(2026, 9, 24)
        denied.shouldBeInstanceOf<KonepsGateOutcome.Denied>().limit shouldBe BudgetLimit.DAILY
        // ① 실제 전송 0 — 원장에 **의도 줄 하나**뿐이다(결말 줄은 전송 뒤에 적힌다).
        recorded.appended.single().kind shouldBe AttemptKind.PENDING
        val sentInFirstRun = recorded.appended.count { it.kind == AttemptKind.HTTP }
        sentInFirstRun shouldBe 0

        // ② 새 날의 run — 적힌 의도 줄의 시각은 **어제**(KST)라 오늘치가 0 이고 상한 하나가 열린다.
        // seed 는 배선과 같은 자리에서 온다: 그 날의 시작으로 원장을 읽는다(`seededBudget` 과 같은 꼴).
        val newDay = LocalDate.of(2026, 9, 24)
        val nextDay =
            testCallGate(
                perDay = 1,
                total = 10,
                now = Instant.parse("2026-09-23T15:00:01Z"),
                alreadySpent = recorded.read().spend(dayStartOf(newDay, COLLECTION_BUDGET_ZONE)),
                ledger = recorded,
            )
        nextDay.send(LIST_CALL, UNREACHABLE, TIMEOUT).shouldBeInstanceOf<KonepsGateOutcome.Sent>()

        val sentOnNewDay = recorded.appended.count { it.kind == AttemptKind.HTTP }
        // 합계가 **상한 하나**다. 앞 판은 첫 run 이 새 날에 하나를 보내 합계가 둘이었다.
        sentInFirstRun + sentOnNewDay shouldBe 1
    }
}

private infix fun <T> Collection<T>.shouldHaveSizeOf(expected: Int) {
    size shouldBe expected
}

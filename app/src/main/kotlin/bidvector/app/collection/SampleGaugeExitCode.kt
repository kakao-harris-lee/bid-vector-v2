package bidvector.app.collection

/**
 * 계기판의 종료 코드(M16/16B D-4) — **둘뿐이다.** 잠글 상태가 없어 `ALREADY_RUNNING`·`UNLOCKABLE` 이
 * 서지 않고, 멈출 예산이 없어 `INCOMPLETE` 도 서지 않는다. 형제 갈래의 열거를 빌려 쓰면 쓰지 않는 값
 * 셋이 래퍼의 번역 표에 남고, 그 자리가 곧 「경보가 거꾸로 우는」 통로다 — 래퍼의 `case` 와 이 열거의
 * **집합 등식**을 `tools/prod-guards-check.sh` 가 잰다.
 *
 * `COMPLETE` 는 **쟀다**이고 관문 미달도 그 값이다 — 통과 여부는 코드가 아니라 결말 줄의
 * `gateEstimatedPass` 칸이다(unit 이 「통과」를 실패로 읽지 않게).
 */
enum class SampleGaugeExitCode(
    val value: Int,
) {
    COMPLETE(0),
    FAILED(1),
}

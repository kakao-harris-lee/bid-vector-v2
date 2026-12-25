package bidvector.app.collection

/**
 * 좁히기를 **여는** 자리(M19/19E E-5 · E-9) — 러너가 run 머리에서 한 번 부른다.
 *
 * 걷기의 이음매와 **갈라 둔 이유**는 차례다: 여는 일은 첫 쪽을 청하기 전에, 러너가 실패를 받는
 * 구간 안에서 한 번 일어나야 한다. 그 차례를 use case 안으로 넣으면 꼴 줄이 첫 쪽 뒤에 서거나
 * (걷는 도중 실패한 run 에서 사라진다) 걷기의 계약이 움직인다(E-4 — 쪽 걷기·끝 술어는 그대로다).
 *
 * 읽기가 실패하면 **예외로 올라간다** — 러너가 그것을 닫힌 사유 어휘로 접어 실패 줄을 쓰고 그 run 은
 * 호출 0 으로 끝난다(E-8).
 */
fun interface CandidateNarrowingOpener {
    fun open(): CandidateNarrowingShape
}

/**
 * 좁히기의 **꼴** — 읽은 계정 수와 갈래 셋의 수다. 이 값이 싣는 것은 **수 넷뿐**이고, 그래서 꼴 줄에
 * 낱말도 계정 키도 계정별 가름도 실리지 않는다(설계 검토의 값 획득 축).
 *
 * 이 수가 없으면 마침 줄의 `candidates=0` 이 「감시 조건을 둔 계정이 없다」와 「그날 통과 집합이
 * 비었다」를 가르지 못하고, 전건 갈래의 계정 하나가 좁히기를 통째로 무르는 날도 예산 소진으로만
 * 보인다.
 *
 * **`data` 가 아니다** — 아무도 `copy`·`componentN`·구조 분해를 쓰지 않고, 그 셋은 이 값을 조각내
 * 다른 꼴로 나르는 길을 밖에 연다. 값 획득 축을 좁게 두는 것이 이 타입의 처분이다.
 */
class CandidateNarrowingShape(
    val accounts: Int,
    val narrowed: Int,
    val fullScan: Int,
    val admitsNothing: Int,
)

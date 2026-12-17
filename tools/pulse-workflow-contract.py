#!/usr/bin/env python3
"""예약 감시 워크플로를 **정본 구조와 등식**으로 잠근다 (M17/17M · verifier r2 H2r2).

세 판을 거쳤고 앞 둘이 같은 자리에서 열렸다.

  1판 텍스트 계수 — 들여쓰기·흐름 매핑·따옴표 하나로 변이 일곱이 초록이었다.
  2판 축별 구조 술어 — YAML 축은 닫혔지만 `run:` **스칼라 안**은 파서에게 그냥 문자열이라,
      그 안을 정규식으로 읽는 술어를 비켜 가는 편집 다섯이 다시 초록이었다(전파 줄 앞의 `exit 0` ·
      캡처 뒤 `rc_*=0` 재대입 · 호출되지 않는 함수 안의 전파 · 항진 조건 · `shell:` 교체).
      step 을 **더하는** 꼴(checkout 뒤에 저장소 스크립트를 덮어쓰는 step)과 `env:` 값을 리터럴
      주소로 바꾸는 꼴도 축별 술어의 밖이었다.

**그래서 축을 늘리지 않는다.** 셸 의미를 쫓는 대신 문서 전체를 **정본과 같은가**로 묻는다. 본문
논리는 `tools/pulse-run.sh` 로 옮겼고 그 거동은 가드가 fixture 로 잰다 — 이 파일이 지는 것은
「워크플로가 **그 스크립트를 부르는 한 줄**인가」뿐이다. 더 할 수 있는 일이 없으면 끌 자리도 없다.

정본에서 **값이 고정되지 않는 자리는 둘**이고, 그 둘만 뜻에서 유도한 술어가 받는다.
  · `on.schedule[*].cron` — 보장(「대개 24 시간 안에」)에서 **나누어** 유도한 최장 공백 상한.
    앞 판은 「예약 간격 = 보장」으로 셈했고 관측이 그 셈을 반증했다(예약 셋 중 둘이 오지 않았다 —
    runbook §9.7 의 「왜 매시간인가」). 예약이 보장만큼 성기면 보장은 서지 않으므로 보장의 창
    안에 예약 시각이 여럿 있어야 한다.
  · checkout 의 `uses` — 핀의 **꼴**(`actions/checkout@<40 자리 16진수>`). 어느 SHA 인지는
    저장소의 액션 핀 게이트가 디렉터리 전체에서 본다(그 축을 두 벌로 두지 않는다).

종료 코드: 0 등식 성립 · 1 어긋남(줄로 보고) · 2 **판정 불가**(파서 부재·파싱 실패·구조 이상).
2 는 초록이 아니다 — 「도구가 없어 재지 못했다」를 통과로 읽으면 게이트가 없는 것과 같다.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

try:
    import yaml
except ModuleNotFoundError:  # 판정 불가 — 초록이 아니다
    sys.stderr.write(
        "pulse-workflow-contract: PyYAML 이 없다 — 구조 판정을 할 수 없다(판정 불가). "
        "러너에 `python3 -c 'import yaml'` 이 서는지 보고, 없으면 그 자리에 설치 걸음을 둔다\n"
    )
    raise SystemExit(2)

# 감시의 보장은 「대개 **24 시간** 안에」다(milestone-17 · runbook §9.7). 주기가 길어지면 보장이
# 조용히 약해지고 그 변경은 문면 어디에도 서지 않는다.
GUARANTEE_HOURS = 24
# **예약은 누락된다** — GitHub 의 예약 실행은 요청이지 보장이 아니고, 몰리는 시각의 예약은 밀리거나
# 버려진다. 그래서 간격을 보장과 같게 두면(앞 판의 셈) 하나가 빠지는 순간 보장이 깨진다. 보장의 창
# 안에 예약 시각이 **스물네 번은** 있어야 한다고 셈하고, 간격 상한은 거기서 나눈다.
SCHEDULES_PER_GUARANTEE = 24
# **셈의 입력을 여기서 잰다**(code review r1 LOW-2·LOW-3). 나눗셈이 들어오면서 두 자리가 열렸다.
#   · 나누는 수가 0 이면 `ZeroDivisionError` 로 죽어 **종료 1**(어긋남)이 된다 — 그 상태는 어긋남이
#     아니라 **재지 못한 것**이다.
#   · `//` 는 나머지를 버리므로 보장의 시간을 7~11 로 바꿔도 상한이 1 그대로다. 그 판은 초록이면서
#     사유 줄에 runbook 과 어긋난 보장을 찍는다.
# 그래서 「나누는 수 ≥ 1」과 「나누어떨어진다」를 단언하고, 어긋나면 **판정 불가**로 선다(파서 부재와
# 같은 갈래다 — 「재지 못한 것은 통과가 아니다」). `or` 가 앞을 먼저 보므로 0 에서 나머지를 세지 않는다.
if SCHEDULES_PER_GUARANTEE < 1 or GUARANTEE_HOURS % SCHEDULES_PER_GUARANTEE:
    sys.stderr.write(
        "pulse-workflow-contract: 간격 상한의 셈이 서지 않는다(판정 불가) — 나누는 수는 1 이상이고 "
        f"보장의 시간이 그 수로 나누어떨어져야 한다(보장 {GUARANTEE_HOURS} 시간 · 그 창 안의 예약 "
        f"{SCHEDULES_PER_GUARANTEE} 번). 나머지를 버리면 보장을 바꿔도 상한이 그대로인 판이 "
        "초록이 된다\n"
    )
    raise SystemExit(2)
MAX_GAP_HOURS = GUARANTEE_HOURS // SCHEDULES_PER_GUARANTEE
CHECKOUT_PIN = re.compile(r"^actions/checkout@[0-9a-f]{40}$")
CRON_PLACEHOLDER = "<유도 술어가 받는다>"
# **cron 은 ASCII 의 닫힌 집합이다**(verifier r2 M-2 · D-20). 칸 **안**의 수만 조이면 칸을 **가르는**
# 자리가 남는다 — `str.split()` 은 유니코드 공백(NBSP · U+3000 · U+2003)과 탭 · 줄바꿈에서도 갈라,
# 칸 사이를 그런 글자로 적은 cron 이 지나갔다. 같은 부류를 한 자리씩 막지 않고 **받는 집합 하나**로
# 닫는다: 쓸 수 있는 글자는 숫자 · `*` · `/` · `,` · `-` 뿐이고, 칸은 **ASCII 공백 하나**로만 갈려
# 정확히 다섯이다(겹친 공백 · 앞뒤 공백 · 탭도 거절한다 — 조이는 쪽이다). 칸 수도 이 꼴이 진다.
CRON_SHAPE = re.compile(r"[0-9*/,-]+(?: [0-9*/,-]+){4}")

# **정본.** 워크플로는 이것과 같아야 한다 — 키 하나가 늘어도, 값 한 글자가 달라도 어긋남이다.
CANONICAL = {
    "name": "pulse",
    "on": {
        "schedule": [{"cron": CRON_PLACEHOLDER}],
        "workflow_dispatch": None,
    },
    "permissions": {"contents": "read"},
    "jobs": {
        "pulse": {
            "runs-on": "ubuntu-latest",
            "steps": [
                {
                    "uses": CHECKOUT_PIN,
                    "with": {"persist-credentials": False},
                },
                {
                    "name": "공개 투영과 서빙 인증서를 함께 잰다",
                    "env": {"BIDVECTOR_PUBLIC_ORIGIN": "${{ vars.BIDVECTOR_PUBLIC_ORIGIN }}"},
                    "run": "./tools/pulse-run.sh",
                },
            ],
        }
    },
}


class StrictLoader(yaml.SafeLoader):
    """같은 매핑에 같은 키가 두 번 오면 거절한다.

    `yaml.safe_load` 는 **조용히 마지막 값**을 택한다. 그러면 이 게이트가 읽는 값과 GitHub 이 읽는
    값이 같아도 **사람이 읽는 값이 다르다** — 그 상태를 통과시키면 리뷰가 거짓 근거 위에 선다.
    """


def _no_duplicate_keys(loader: StrictLoader, node: yaml.MappingNode, deep: bool = False) -> dict:
    seen: set = set()
    for key_node, _ in node.value:
        key = loader.construct_object(key_node, deep=deep)
        if key in seen:
            raise yaml.constructor.ConstructorError(
                None, None, f"중복 키 '{key}'", key_node.start_mark
            )
        seen.add(key)
    return yaml.SafeLoader.construct_mapping(loader, node, deep=deep)


StrictLoader.add_constructor(
    yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG,
    lambda loader, node: _no_duplicate_keys(loader, node),
)


def top_key_tokens(text: str, fails: list[str]) -> None:
    """최상위 키를 **토큰 그대로** 읽어 철자 등식으로 본다.

    값으로 읽으면 안 되는 이유: YAML 1.1 의 implicit resolver 는 `on`·`ON`·`On`·`yes`·`true` 를
    **모두 불리언 True** 로 읽는다. 그래서 「불리언 키는 `on` 이다」로 모으면 `ON:`·`yes:` 로 쓴
    사본이 정본 등식을 **지난다**(verifier r3 M1 이 실측). GitHub 은 그 철자를 `on` 으로 읽지
    않으므로 그 워크플로는 **트리거가 없는** 무효 판이 되고, 예약도 실패 통지도 없다.

    `yaml.compose` 는 생성자를 돌리지 않고 노드 그래프만 만든다 — 키 노드의 `value` 가 **쓰인
    그대로의 문자열**이다(`on:` 과 `"on":` 은 둘 다 `on`, `ON:` 은 `ON`). 그래서 여기서는
    ⓐ 같은 철자가 두 번인가 ⓑ 철자 집합이 정본의 키 집합과 같은가 둘만 본다.
    """
    try:
        root = yaml.compose(text, Loader=StrictLoader)
    except yaml.YAMLError as error:  # 본문 파싱에서 같은 오류를 다시 낸다
        fails.append(f"최상위 키를 토큰으로 읽지 못했다: {error}")
        return
    if not isinstance(root, yaml.MappingNode):
        fails.append("최상위가 매핑이 아니다")
        return
    tokens = [key.value for key, _ in root.value]
    duplicated = sorted({token for token in tokens if tokens.count(token) > 1})
    if duplicated:
        fails.append(
            f"최상위에 같은 키가 두 번 있다: {duplicated} — PyYAML 에게는 다른 키여도 "
            "GitHub 에게는 같은 키이고, 그 워크플로는 무효가 된다(무효가 된 예약은 실패 통지조차 "
            "내지 않는다)"
        )
    extra = sorted(set(tokens) - set(CANONICAL))
    missing = sorted(set(CANONICAL) - set(tokens))
    if extra or missing:
        fails.append(
            f"최상위 키의 **철자**가 정본과 다르다 — 정본에 없는 철자 {extra} · 빠진 철자 "
            f"{missing}. `ON`·`On`·`yes` 는 YAML 에게 `on` 과 같은 값이지만 GitHub 에게는 "
            "**다른 키**다(트리거가 사라진다)"
        )


def normalize_top_keys(document: dict) -> dict:
    """토큰 검사를 지난 문서의 불리언 키 `True` 를 값 비교를 위해 `on` 으로 되돌린다."""
    if True in document:
        document = dict(document)
        document["on"] = document.pop(True)
    return document


def field_number(text: str) -> int | None:
    """칸의 수를 **ASCII 숫자열 전체 일치**로만 읽는다. 아니면 None (verifier r1 「참고」).

    `str.isdigit()` · `\\d` · 맨 `int()` 에 기대지 않는 까닭: 셋 다 **유니코드 숫자**를 받고
    (전각 `３７` · 아라비아-인도 `٢٣`), `int()` 는 부호 · 밑줄 · 둘레 공백까지 받는다
    (`+7` · `1_2` · ` 7 `). **GitHub 이 그런 꼴을 받는다는 보장이 없다**(재지 않았다 — 워크플로를
    띄우지 않는다). 받지 않으면 예약이 서지 않고 통지도 없으므로, 게이트에서는 오탐이 미탐보다
    낫다 — 분 칸의 범위 술어가 막으려던 것과 같은 결과다.
    두 자리까지만 받는다(분 0~59 · 시 0~23 · 걸음은 그 안이다) — 조이는 쪽이다.
    """
    return int(text) if re.fullmatch(r"[0-9]{1,2}", text) else None


def hours_matched(field: str) -> tuple[list[int], str | None]:
    """cron 시 필드가 가리키는 시각 — `*`·`*/N`·목록·범위. 꼴이 아니면 `([], 사유)`.

    사유를 **갈라서** 낸다: 어느 항목의 무엇이 틀렸는지를 말하지 않으면, 고치는 사람이 칸 전체를
    다시 읽어야 한다.
    """
    if field == "*":
        return list(range(24)), None
    hours: set = set()
    for item in field.split(","):
        part, step = item, 1
        if "/" in item:
            part, raw_step = item.split("/", 1)
            number = field_number(raw_step)
            if number is None or number == 0:
                return [], f"걸음이 1 이상이고 두 자리까지인 ASCII 수가 아니다(`{item}`)"
            step = number
        # **빈 부분을 `*` 로 읽지 않는다**(verifier r1 「참고」) — `0,` · `,` · `/1` 은 앞 판이
        # 「모든 시각」으로 읽어 통과시켰다. 받는다는 보장이 없는 꼴이다(재지 않았다).
        if part == "":
            return [], f"항목이 비었다 — 칸 `{field}` 의 빈 자리는 `*` 가 아니다"
        if part == "*":
            start, end = 0, 23
        elif "-" in part:
            bounds = [field_number(bound) for bound in part.split("-", 1)]
            if None in bounds:
                return [], f"범위의 끝이 두 자리까지의 ASCII 수가 아니다(`{item}`)"
            start, end = bounds
        else:
            start = end = field_number(part)
            if start is None:
                return [], f"항목이 `*`·범위·두 자리까지의 ASCII 수가 아니다(`{item}`)"
        if not (0 <= start <= 23 and 0 <= end <= 23 and start <= end):
            return [], f"항목이 0~23 의 오름 범위가 아니다(`{item}`)"
        hours.update(range(start, end + 1, step))
    return sorted(hours), None


def cron_fault(cron: str) -> str | None:
    """이 cron 의 **꼴**이 서는가. 오지 않는 날을 기다리거나 상한보다 성기면 사유를, 성하면 None.

    **「실제로 떴는가」는 이 술어의 축이 아니다** — 예약은 요청이고 몰리는 시각의 것은 버려진다
    (그래서 상한을 보장에서 나눠 얻는다). 재는 것은 cron 이 가리키는 시각의 꼴뿐이다.

    사유를 **갈라서** 낸다(code review r2 LOW-2): 앞 판은 분 칸이 `*/5` 인 판(보장을 **강화**하는
    변경)에도 「날짜를 고정한 cron 은 오지 않는 날을 기다린다」를 찍어 입력을 오진했다.
    """
    # **꼴을 칸 해석보다 먼저 본다** — 가르는 자리가 틀렸으면 칸의 수를 읽어도 뜻이 없다.
    if not CRON_SHAPE.fullmatch(cron):
        return (
            f"cron 이 ASCII 의 닫힌 집합이 아니다(`{cron}`) — 쓸 수 있는 글자는 숫자 · `*` · `/` ·"
            " `,` · `-` 이고, 칸은 ASCII 공백 하나로만 갈려 다섯이어야 한다(겹친 공백 · 앞뒤 공백 ·"
            " 탭 · 줄바꿈 · 유니코드 공백은 받지 않는다)"
        )
    # 칸 수는 위 꼴이 이미 졌다 — 여기서 다시 세지 않는다.
    minute, hour, dom, month, dow = cron.split(" ")
    minute_value = field_number(minute)
    if minute_value is None or minute_value > 59:
        return (
            f"분 칸이 **고정된 0~59 의 두 자리 ASCII 수**가 아니다(`{minute}`) — 정시 쏠림을 피해"
            " 한 분에 고정한다 · 범위 밖의 값도, 두 자리를 넘는 수도 **받는다는 보장이 없다**"
            "(재지 않았다). 받지 않으면 예약이 서지 않고 통지도 없다"
        )
    if (dom, month, dow) != ("*", "*", "*"):
        return f"날짜·월·요일을 고정했다(`{dom} {month} {dow}`) — 오지 않는 날을 기다리는 꼴이다"
    hours, hours_fault = hours_matched(hour)
    if hours_fault:
        return f"시 칸이 24 시간 안의 꼴이 아니다(`{hour}`) — {hours_fault}"
    gaps = [later - earlier for earlier, later in zip(hours, hours[1:])]
    gaps.append(24 - hours[-1] + hours[0])
    gap = max(gaps)
    if gap > MAX_GAP_HOURS:
        return (
            f"최장 공백이 {gap} 시간이다 — 상한은 {MAX_GAP_HOURS} 시간이다(보장 "
            f"{GUARANTEE_HOURS} 시간 ÷ 그 창 안에 있어야 하는 예약 {SCHEDULES_PER_GUARANTEE} 번). "
            "예약은 누락되므로 간격을 보장과 같게 두면 보장이 서지 않는다"
        )
    return None


def compare(canonical, actual, path: str, fails: list[str]) -> None:
    """정본과 **같은가**. 값이 고정되지 않는 자리만 유도 술어가 받는다."""
    if isinstance(canonical, re.Pattern):
        if not isinstance(actual, str) or not canonical.fullmatch(actual):
            fails.append(f"{path} 가 정본의 꼴(`{canonical.pattern}`)과 다르다: {actual!r}")
        return
    if canonical == CRON_PLACEHOLDER:
        if not isinstance(actual, str):
            fails.append(f"{path} 가 문자열이 아니다: {actual!r}")
            return
        fault = cron_fault(actual)
        if fault:
            fails.append(f"{path}(`{actual}`) — {fault}")
        return
    if isinstance(canonical, dict):
        if not isinstance(actual, dict):
            fails.append(f"{path} 가 매핑이 아니다: {type(actual).__name__}")
            return
        extra = sorted(str(key) for key in set(actual) - set(canonical))
        missing = sorted(str(key) for key in set(canonical) - set(actual))
        if extra or missing:
            fails.append(
                f"{path} 의 키 집합이 정본과 다르다 — 정본에 없는 키 {extra} · 빠진 키 {missing}"
            )
        for key in sorted(set(canonical) & set(actual), key=str):
            compare(canonical[key], actual[key], f"{path}.{key}", fails)
        return
    if isinstance(canonical, list):
        if not isinstance(actual, list):
            fails.append(f"{path} 가 열이 아니다: {type(actual).__name__}")
            return
        if len(canonical) != len(actual):
            # **사유는 그 자리의 것만 말한다**(cr r1 LOW-1). 앞 판은 어느 목록이 어긋나도 step 의
            # 문장을 함께 찍어, 예약 항목을 늘린 변이(우회 표 4 행)에 무관한 사유가 붙었다.
            reason = (
                f"{path} 의 항목 수가 정본과 다르다(정본 {len(canonical)} · 실제 {len(actual)}) — "
                "**목록 등식**이다"
            )
            if path.endswith("steps"):
                reason += (
                    ": step 을 더하는 꼴도 어긋남이고, 더한 step 은 checkout 뒤에서 저장소 "
                    "스크립트를 덮어쓸 수 있다"
                )
            fails.append(reason)
            return
        for index, (left, right) in enumerate(zip(canonical, actual)):
            compare(left, right, f"{path}[{index}]", fails)
        return
    if canonical != actual:
        fails.append(f"{path} 가 정본과 다르다 — 정본 {canonical!r} · 실제 {actual!r}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("workflow")
    args = parser.parse_args()

    try:
        text = pathlib.Path(args.workflow).read_text(encoding="utf-8")
        document = yaml.load(text, Loader=StrictLoader)
    except OSError as error:
        sys.stderr.write(f"pulse-workflow-contract: 워크플로를 읽지 못했다: {error}\n")
        return 2
    except yaml.YAMLError as error:
        sys.stderr.write(f"pulse-workflow-contract: YAML 을 파싱하지 못했다(판정 불가): {error}\n")
        return 2
    if not isinstance(document, dict):
        sys.stderr.write("pulse-workflow-contract: 워크플로가 매핑이 아니다(판정 불가)\n")
        return 2

    fails: list[str] = []
    top_key_tokens(text, fails)
    if not fails:
        compare(CANONICAL, normalize_top_keys(document), "<워크플로>", fails)

    if fails:
        for line in fails:
            print(f"  FAIL: {line}", file=sys.stderr)
        return 1
    print("  ok  문서 전체가 정본 구조와 같다(값이 고정되지 않는 자리는 cron·checkout 핀 둘뿐)")
    # **잰 것만 말한다**(cr r1 MEDIUM-1). 이 게이트가 보는 것은 예약의 **꼴**이고 「실제로 떴는가」는
    # 보지 못한다 — 그 구분이 이 slice 가 세운 사실이다(관측: 촘촘한 cron 도 뜨지 않는다).
    print(
        f"  ok  예약 꼴이 촘촘하다 — 최장 공백 ≤ {MAX_GAP_HOURS} 시간"
        f"(보장 {GUARANTEE_HOURS} 시간의 창 안에 예약 {SCHEDULES_PER_GUARANTEE} 번)."
        " 실제로 떴는가는 이 게이트의 축이 아니다"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

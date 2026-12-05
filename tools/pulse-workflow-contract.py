#!/usr/bin/env python3
"""예약 감시 워크플로의 **끌 수 있는 자리**를 YAML 구조로 판정한다 (M17/17M · verifier r1 H2).

앞 판은 텍스트 grep 이었고 **변이 일곱이 전부 초록**이었다. 들여쓰기·흐름 매핑·따옴표 하나가
술어를 비켜 가고, 비켜 간 자리마다 감시가 조용히 꺼진다:

  · `- {if: false, run: "true"}`  — 흐름 매핑이라 `if` 앞 글자가 `{` 다
  · job 수준 `permissions: write-all` — 열 0 의 블록만 읽는 술어 밖이다
  · `runs-on: no-such-label`        — 영원히 대기하고 **실패하지 않는다**
  · `${{ vars.X || 'https://…' }}`  — 「변수 부재 → exit 3」이 영원히 오지 않는다
  · `cron: '0 0 30 2 *'`            — 2 월 30 일은 **오지 않는다**
  · `run: echo ./tools/pulse-check.sh …` — 호출 **문자열**은 있고 실행은 없다
  · 최상위 키 중복                   — 파서가 조용히 마지막 값을 택한다

그래서 열거를 늘리지 않고 **파서를 통과한 구조**에 대고 묻는다. 우회하려면 YAML 의 뜻 자체를
바꿔야 하고, 그러면 GitHub 이 읽는 것도 같이 바뀐다.

종료 코드: 0 전부 통과 · 1 위반(줄로 보고) · 2 **판정 불가**(파서 부재·파싱 실패). 2 는 초록이
아니다 — 「도구가 없어 재지 못했다」를 통과로 읽으면 게이트가 없는 것과 같다.
"""

from __future__ import annotations

import argparse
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

# 감시의 보장은 「대개 **6 시간** 안에」다(milestone-17 · runbook §9.7). 그 수가 이 축의 유일한
# 입력이다 — 주기가 길어지면 보장이 조용히 약해지고, 그 변경은 문면 어디에도 서지 않는다.
MAX_GAP_HOURS = 6
ALLOWED_RUNNER_LABELS = ("ubuntu-latest",)
SWALLOWING_TOKENS = ("|| true", "|| :", "|| exit 0", "set +e", "; true", "|| rc=0")
FORBIDDEN_KEYS = ("if", "continue-on-error")
EXPRESSION = re.compile(r"\$\{\{(.*?)\}\}", re.DOTALL)


class StrictLoader(yaml.SafeLoader):
    """같은 매핑에 같은 키가 두 번 오면 거절한다.

    `yaml.safe_load` 는 **조용히 마지막 값**을 택한다. 그래서 `permissions: {contents: read}` 를
    남겨 둔 채 아래에 둘째 `permissions` 를 더하면, 이 게이트가 읽는 값과 GitHub 이 읽는 값이
    같아도 **사람이 읽는 값이 다르다** — 그 상태를 통과시키면 리뷰가 거짓 근거 위에 선다.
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


def walk(node, path=()):
    """문서의 모든 매핑·열을 (경로, 값) 으로 낸다 — 깊이와 꼴에 **무관하게** 본다."""
    yield path, node
    if isinstance(node, dict):
        for key, value in node.items():
            yield from walk(value, path + (str(key),))
    elif isinstance(node, list):
        for index, value in enumerate(node):
            yield from walk(value, path + (f"[{index}]",))


def hours_matched(field: str) -> list[int]:
    """cron 시 필드가 가리키는 시각 — `*`·`*/N`·목록·범위."""
    if field == "*":
        return list(range(24))
    hours: set = set()
    for part in field.split(","):
        step = 1
        if "/" in part:
            part, raw_step = part.split("/", 1)
            step = int(raw_step)
        if part in ("*", ""):
            start, end = 0, 23
        elif "-" in part:
            start, end = (int(x) for x in part.split("-", 1))
        else:
            start = end = int(part)
        hours.update(range(start, end + 1, step))
    return sorted(hours)


def max_gap_hours(cron: str) -> float:
    """이 cron 이 **실제로 도는** 최장 공백(시간). 돌지 않으면 무한이다."""
    fields = cron.split()
    if len(fields) != 5:
        return float("inf")
    minute, hour, dom, month, dow = fields
    # 날짜·월·요일을 고정하면 「도는 꼴」이 아니다 — `0 0 30 2 *` 는 2 월 30 일을 기다린다.
    if (dom, month, dow) != ("*", "*", "*"):
        return float("inf")
    if not re.fullmatch(r"\d{1,2}", minute):
        return float("inf")
    try:
        hours = hours_matched(hour)
    except ValueError:
        return float("inf")
    if not hours:
        return float("inf")
    gaps = [b - a for a, b in zip(hours, hours[1:])]
    gaps.append(24 - hours[-1] + hours[0])
    return max(gaps)


def check(document: dict, required_scripts: list[str]) -> tuple[list[str], list[str]]:
    oks: list[str] = []
    fails: list[str] = []

    # ① 조건·무시 키는 **어느 깊이에도** 없다(흐름 매핑도 파서가 같은 매핑으로 읽는다).
    for key in FORBIDDEN_KEYS:
        found = [
            "." + ".".join(path)
            for path, node in walk(document)
            if isinstance(node, dict) and key in node
        ]
        if found:
            fails.append(
                f"'{key}' 키가 {len(found)} 자리에 있다({', '.join(found)}) — "
                "조건과 무시는 조용한 off 스위치다(skip 은 실패가 아니라 job 이 초록이다)"
            )
        else:
            oks.append(f"'{key}' 키 → 0 (모든 깊이)")

    # ② `permissions` 는 **모든 수준**에서 `{contents: read}` 와 같다(job 수준이 최상위를 덮는다).
    blocks = [
        ("." + ".".join(path) if path else "<최상위>", node["permissions"])
        for path, node in walk(document)
        if isinstance(node, dict) and "permissions" in node
    ]
    if not blocks:
        fails.append("`permissions` 블록이 없다 — 기본 토큰은 저장소 설정이 정하고 그것은 이 파일 밖이다")
    else:
        wrong = [f"{where}={value!r}" for where, value in blocks if value != {"contents": "read"}]
        if wrong:
            fails.append(
                f"`permissions` 가 `{{contents: read}}` 가 아닌 자리 {len(wrong)}: {', '.join(wrong)} — "
                "감시의 반경을 감시의 값보다 크게 만들지 않는다"
            )
        else:
            oks.append(f"`permissions` 블록 {len(blocks)} 개 전부 == {{contents: read}}")

    # ③ 예약이 **실제로 돈다** — 보장이 「대개 6 시간」이므로 최장 공백이 그 수 이하다.
    schedules = (document.get("on") or document.get(True) or {}).get("schedule") or []
    crons = [entry.get("cron") for entry in schedules if isinstance(entry, dict)]
    if not crons:
        fails.append("`on.schedule.cron` 이 없다 — 예약 없는 감시는 아무도 돌리지 않는다")
    else:
        gaps = {cron: max_gap_hours(cron) for cron in crons}
        worst = min(gaps.values())
        if worst > MAX_GAP_HOURS:
            fails.append(
                f"예약의 최장 공백이 {gaps} 시간이다 — 보장은 「대개 {MAX_GAP_HOURS} 시간 안에」이고 "
                "날짜를 고정한 cron 은 **오지 않는 날**을 기다린다"
            )
        else:
            oks.append(f"예약 최장 공백 {worst} 시간 ≤ {MAX_GAP_HOURS}")

    # ④ 러너 라벨 — 없는 라벨은 **영원히 대기하고 실패하지 않는다**(조용한 off 스위치).
    jobs = document.get("jobs") or {}
    bad_runner = [
        f"{name}={job.get('runs-on')!r}"
        for name, job in jobs.items()
        if isinstance(job, dict) and job.get("runs-on") not in ALLOWED_RUNNER_LABELS
    ]
    if bad_runner:
        fails.append(
            f"`runs-on` 이 허용 라벨 {ALLOWED_RUNNER_LABELS} 밖인 job {len(bad_runner)}: "
            f"{', '.join(bad_runner)} — 없는 라벨의 job 은 큐에서 기다리다 사라진다(실패가 아니다)"
        )
    else:
        oks.append(f"`runs-on` {len(jobs)} job 전부 ∈ {ALLOWED_RUNNER_LABELS}")

    # ⑤ `${{ }}` 표현식: 폴백 금지 + 변수는 `env:` 에서만.
    fallbacks: list[str] = []
    in_run: list[str] = []
    for path, node in walk(document):
        if not isinstance(node, str):
            continue
        for expression in EXPRESSION.findall(node):
            where = "." + ".".join(path)
            if "||" in expression:
                fallbacks.append(where)
            if ("vars." in expression or "secrets." in expression) and path and path[-1] == "run":
                in_run.append(where)
    if fallbacks:
        fails.append(
            f"`${{{{ … || … }}}}` 폴백이 {len(fallbacks)} 자리에 있다({', '.join(fallbacks)}) — "
            "기본값을 주면 「변수 부재 → exit 3」이 **영원히 오지 않고** 감시가 남의 주소를 본다"
        )
    else:
        oks.append("표현식 폴백(`||`) → 0")
    if in_run:
        fails.append(
            f"변수·비밀이 `run:` 본문에 보간된다({', '.join(in_run)}) — 값이 셸 조립에 섞인다. "
            "`env:` 로 받아 셸 변수로 읽는다"
        )
    else:
        oks.append("`run:` 본문의 변수 보간 → 0")

    # ⑥ 술어가 **실제로 실행되고** 실패가 job 의 코드로 전파된다.
    runs = [
        (".".join(path), node["run"])
        for path, node in walk(document)
        if isinstance(node, dict) and isinstance(node.get("run"), str)
    ]
    body = "\n".join(run for _, run in runs)
    swallowed = [token for token in SWALLOWING_TOKENS if token in body]
    if swallowed:
        fails.append(
            f"실패를 삼키는 꼴 {swallowed} 가 `run:` 본문에 있다 — 술어가 돌아도 job 은 초록이다"
        )
    else:
        oks.append(f"삼키는 꼴 {len(SWALLOWING_TOKENS)} 종 → 0")

    for script in required_scripts:
        # **줄 머리**의 호출만 실행이다: `echo ./tools/x.sh …` 는 문자열이고 아무것도 재지 않는다.
        invocation = re.compile(
            r"^\s*" + re.escape(script) + r"\b[^\n]*?\|\|\s*(rc_[A-Za-z_]+)=\$\?\s*$",
            re.MULTILINE,
        )
        captured = {match.group(1) for _, run in runs for match in invocation.finditer(run)}
        if not captured:
            mentioned = script in body
            fails.append(
                f"{script} 를 **줄 머리에서 실행하고** 코드를 `rc_*` 로 잡는 줄이 없다"
                + (" — 이름은 본문에 있다(문자열일 뿐 실행이 아니다)" if mentioned else "")
            )
            continue
        propagated = {
            variable
            for variable in captured
            if re.search(r'exit\s+"\$\{?' + variable + r'\}?"', body)
        }
        if propagated:
            oks.append(f"{script} → {sorted(propagated)} 로 잡고 `exit` 로 전파")
        else:
            fails.append(
                f"{script} 의 코드를 {sorted(captured)} 로 잡고 `exit` 에 쓰지 않는다 — "
                "잡은 코드를 버리면 삼킨 것과 같다"
            )

    return oks, fails


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("workflow")
    parser.add_argument("--require", action="append", default=[], metavar="SCRIPT")
    args = parser.parse_args()

    try:
        with open(args.workflow, encoding="utf-8") as handle:
            document = yaml.load(handle, Loader=StrictLoader)
    except OSError as error:
        sys.stderr.write(f"pulse-workflow-contract: 워크플로를 읽지 못했다: {error}\n")
        return 2
    except yaml.YAMLError as error:
        sys.stderr.write(f"pulse-workflow-contract: YAML 을 파싱하지 못했다(판정 불가): {error}\n")
        return 2
    if not isinstance(document, dict):
        sys.stderr.write("pulse-workflow-contract: 워크플로가 매핑이 아니다(판정 불가)\n")
        return 2

    oks, fails = check(document, args.require)
    for line in oks:
        print(f"  ok  {line}")
    for line in fails:
        print(f"  FAIL: {line}", file=sys.stderr)
    return 1 if fails else 0


if __name__ == "__main__":
    raise SystemExit(main())

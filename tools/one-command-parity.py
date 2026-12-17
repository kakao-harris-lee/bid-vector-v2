#!/usr/bin/env python3
"""`tools/one-command-check.sh` 의 세 절 ↔ `ci.yml` 세 job 의 **명령 등식**을 잰다.

왜 있는가: 완료 조건 1 의 스크립트가 도는 명령은 `check`·`ml-engine`·`web` 세 job 이 도는 명령
**그대로**여야 한다(하네스 2026-09-12 「줄일 수 있는 단위는 게이트가 아니라 job」). 지금까지 그
등식을 지킨 것은 주석과 리뷰뿐이었고 **어긋난 적이 두 번 있다**(F-6 의 `qualityBaseline`,
cr-shell H-1 의 중복 래칫 — 둘 다 「job 에는 있는데 스크립트에는 없다」였고, 그동안 로컬
acceptance 는 그 게이트를 한 번도 돌리지 않았다). `check` job 이 그 스크립트를 **조건부로만**
돌게 되면서 그 등식이 PR 마다 지는 무게가 커졌다 — 세 job 이 초록이면 「그 스크립트가 도는 명령은
전부 이 PR 위에서 돌았다」가 서야 하기 때문이다. 그래서 주석에서 **게이트**로 올린다.

**무엇을 견주는가**: (작업 디렉터리, 명령 줄)의 **열**이다 — 차례까지 같아야 한다.
  · CI 쪽은 그 job 에서 `run` 을 가진 step 을 차례대로, **CI 전용 step 을 뺀** 나머지.
    작업 디렉터리는 step 의 것, 없으면 job 의 기본, 없으면 저장소 뿌리.
  · CI 전용의 표지는 step `id` 의 접두 `ci-only-` 다 — 이름의 글자가 아니다. 그 id 의 집합은 아래
    `CI_ONLY_STEPS` 가 **닫힌 집합으로 들고 등식으로** 잰다(빠진 것도 남는 것도 붉다). 새 step 을
    CI 전용으로 돌리려면 워크플로와 이 파일 **두 자리**를 고쳐야 한다.
  · **받는 키의 집합으로 닫는다 — 금지할 키를 세지 않는다**: 뿌리 · 견주는 세 job · 견주는 step ·
    CI 전용 step(id 마다). 든 금지 키(`if`·`continue-on-error`)는 1, **모르는 키는 2** 다.
  · **조건 step 은 `env`·`run` 을 글자로 들고**(`CONDITION_ENV`·`CONDITION_RUN`), 게이트가 돌 때마다
    그 든 글자를 임시 저장소에서 **든 입력들로** 돌려 (종료 코드, 출력)을 단언한다. 한쪽만 고치면
    글자 등식이 받고, 두 자리를 같이 고쳤을 때 거동 하네스가 받는 것은 **든 입력에서 거동이 달라지는
    고침뿐이다** — 든 입력 밖에서만 갈리는 고침(러너의 환경 변수로 갈리는 가지)은 받지 못한다.
  · 스크립트 쪽은 절 머리 주석으로 자르고 `cd` 를 따라간다. **버리는 줄은 닫힌 꼴 전체 일치일
    때뿐이다** — 빈 줄 · 주석만인 줄 · 단계 머리 출력의 한 꼴(`_STEP_HEADER`) · `cd` 의 받는 두 꼴
    (`CD_TARGETS`). 그 밖은 전부 명령 줄로 열에 들어가고, 짝이 없으면 붉는다. 접두로 버리면 그 줄에
    세미콜론으로 붙인 무엇이든 지나간다(실측으로 열렸던 자리). 머리말(절 머리 앞)은
    `SCRIPT_PREAMBLE` 이 글자로 든다 — 거기에 `exit` 한 줄을 넣어 전건을 통째로 건너뛰는 길도 닫는다.
  · **버리거나 따라가는 줄은 맨 위 층의 명령 자리에 선다** — 단계 머리 줄과 `cd` 줄마다 **그 앞이
    bash 가 보기에 끝난 프로그램인가**를 묻고, 견주는 step 의 `run` 도 저마다 끝난 프로그램이어야
    한다(실행하지 않는 구문 검사). 앞 판은 줄 끝의 연산자를 **글자로** 셌고, 연산자 뒤에 주석 하나를
    붙이면 그 술어를 지나갔다 — 술어는 문자열이 아니라 구조로 닫는다.
  · D-1 의 조건식과 그 조건을 보는 step 의 수(넷)도 글자·수로 든다 — S-20 의 조건을 「언제나 거짓」
    으로 바꾸거나 그 자리를 늘리면 붉다.
  · **자기 대조의 수를 든다**(`NEGATIVE_CONTROLS` · `CONDITION_CASE_COUNT` — 수는 그 상수 한 자리에만
    적는다). 통과 문면의 수는 **실제로 돈 것**에서 오고, 든 수와 다르면 판정 불가다(글자 상수였을
    때는 대조를 꺼도 같은 문면이 찍혔다).

**끝 증인도 매 실행 잰다**(chore 2026-12-17): 그 스크립트의 0 이 「끝 단계까지 돌았다」를 뜻하게 하는
머리말(바깥·안 실행 · 단계 머리 함수)은 위 `SCRIPT_PREAMBLE` 이 글자로 들고 있다. 그 **든 글자** 뒤에
지어낸 본문과 끝 단계 줄을 붙여 임시 디렉터리에서 돌리고 종료 코드를 단언한다(`END_WITNESS_CASES`).
재는 것은 「마지막으로 돈 단계 머리가 끝 단계인가」 하나이고, 재는 자리가 그 셸의 **밖**이라 안에서
일어난 일의 종류에 매이지 않는다 — 금지할 줄을 세지 않는다. 그 **끝 이름은 한 자리다**(D-7): 스크립트의
마지막 단계 머리 줄이 든 끝 이름과 다르거나 없으면 어긋남(1)이다. 그 줄은 버리는 꼴이라 견주는 열에 없고
이름은 머리말 쪽에만 글자로 있어, 한 자리만 고친 저자가 그러지 않으면 전건의 **끝에서야** 붉음을 본다.

**막지 않는 것**(경계):
  ① 이 파일 자신이나 든 집합·든 수를 고치는 저자 — 리뷰가 본다.
  ② 두 쪽에서 **같이** 약하게 바꾼 명령 — 각 게이트가 받을 일이다.
  ③ 명령은 같은데 **한 장비에서 차례로 돌 때만** 깨지는 일 — 스크립트를 통째로 도는 자리(main 의
     push · 스크립트/워크플로/이 파일을 만진 PR)에서만 보인다.
  ④ **CI 전용 step 의 `run` 내용** — 조건 step 말고는 글자를 들지 않는다. 그 안에서 뒤 step 의 환경을
     바꾸는 길(예: 셸 초기화 파일을 `$GITHUB_ENV` 로 내보내는 한 줄)은 이 게이트 밖이고, 그것은
     「한쪽만 고치는 일」이 아니라 워크플로를 일부러 고치는 저자다 — 리뷰가 본다.
  ⑤ `uses` step — `run` 이 없으면 열에 들지 않는다(로컬 액션은 핀 게이트가 잡는다).
  ⑥ **조용히 덜 도는 꼴** — step 경계의 실행 상태와 흐름. 두 쪽에 **같은** 줄을 두어도 job 은 step 마다
     새 셸이라 전부 돌고, 스크립트는 한 셸이라 거기서 조용히 끝난다. 열은 같으므로 이 게이트의 **등식**
     은 보지 못한다. 그 가운데 **「0 으로 끝나면서 끝 단계에 닿지 못하는」 쪽은 닫혔다**(chore
     2026-12-17 — 그 스크립트가 끝 증인을 스스로 들고, 이 게이트가 든 머리말을 매 실행 돌려 잰다. 위
     「끝 증인도 매 실행 잰다」). 남는 것은 넷이다: ⓐ **끝까지 가면서 뒤 명령의 거동을 바꾸는 줄**
     (오류를 삼키는 설정 따위 — 조용히 끝나는 것이 아니라 붉어야 할 것이 초록이 되는 꼴이고, 끝 증인이
     재는 축이 아니다) ⓑ 증인을 **위조**하는 저자(끝 단계의 단계 머리를 일찍 부르는 것 · 그 임시 파일에
     직접 쓰는 것) ⓒ 그 환경 값을 미리 넣어 **바깥 실행을 건너뛰는** 호출 ⓓ 머리말과 이 파일을 함께
     고치는 저자(글자 등식이 들어 두 자리다 — 리뷰가 본다).
  ⑦ **든 입력 밖에서만 갈리는 조건 step 의 가지** — 하네스의 env 에 없는 값(`GITHUB_ACTIONS` 같은
     러너 표지)으로 갈리게 고치면, 하네스에서는 든 거동이 나고 러너에서는 다르다. 든 입력을 늘리는
     것으로는 끝이 없다 — 저자 모델 밖(게이트를 지나가려고 지어낸 꼴)이고 리뷰가 본다.

**종료 코드는 선례와 같다 — `0 통과 · 1 어긋남 · 2 판정 불가`.** 「어긋났다」만 1 이다. 깨진 YAML ·
없는 job · 절 머리 없음 · 모르는 `cd` 꼴 · 식으로 적은 작업 디렉터리 · **모르는 키** · 한쪽 열이 빔 ·
조건 step 의 거동이 든 것과 다름 · **끝 증인의 거동이 든 것과 다름** · 자기 대조가 든 수만큼 돌지
않음은 전부 2 다. **본 판정을 먼저
돌려 그 2 를 가른 뒤** 음성 대조를 돈다 — 차례가 반대였을 때 깨진 입력이 traceback 과 1 로 끝났다.
재지 못한 것은 통과가 아니다.

실행:

    cd ml-engine && uv run --no-sync python ../tools/one-command-parity.py \
      ../.github/workflows/ci.yml ../tools/one-command-check.sh
"""

from __future__ import annotations

import difflib
import os
import posixpath
import re
import subprocess
import sys
import tempfile
import traceback
from pathlib import Path
from typing import Any

try:
    import yaml
except ImportError as exc:  # 러너에 파서가 없으면 **통과가 아니라 정지**다.
    sys.stderr.write(f"PyYAML 을 import 하지 못했다 — 두 쪽을 견줄 수 없다(판정 불가): {exc}\n")
    raise SystemExit(2) from exc

Column = list[tuple[str, str]]

# (job 이름, 스크립트의 절 머리 주석). 차례도 이 순서여야 한다.
SECTION_HEADS: tuple[tuple[str, str], ...] = (
    ("check", "# ---- Kotlin(check job) ----"),
    ("ml-engine", "# ---- Python(ml-engine job, working-directory: ml-engine) ----"),
    ("web", "# ---- web(web job, working-directory: web) ----"),
)

CI_ONLY_PREFIX = "ci-only-"

# **받는 키의 집합으로 닫는다 — 금지할 키를 세지 않는다**(D-8). 앞 판은 `if`·`continue-on-error` 만
# 세었고, 세지 않은 키가 전부 열려 있었다: step 수준 `shell`(기본 셸의 `-e` 가 사라져 첫 줄이 붉어도
# step 이 초록) · job 수준 `needs`·`strategy`(건너뛴 job 은 필수 check 에 Success 로 보고된다) ·
# 조건 step 의 `continue-on-error`(닫힌 쪽 실패가 열린 쪽 실패가 된다) · step 수준 `env`.
#
# 종료 코드: **든 금지 키(`if`·`continue-on-error`)는 1**(어긋남), **모르는 키는 2**(게이트가 그 뜻을
# 재지 못한다). 둘 다 초록이 아니다.
BANNED_KEYS = frozenset({"if", "continue-on-error"})
# YAML 1.1 은 따옴표 없는 `on` 을 참거짓으로 읽는다 — 그 한 자리만 글자로 되돌려 센다.
WORKFLOW_ROOT_KEYS = frozenset({"name", "on", "permissions", "concurrency", "jobs"})
JOB_KEYS = frozenset({"runs-on", "steps", "timeout-minutes", "defaults"})
JOB_DEFAULTS_KEYS = frozenset({"run"})
JOB_DEFAULTS_RUN_KEYS = frozenset({"working-directory"})  # 셸이 생기면 모르는 키 → 2
COMPARED_STEP_KEYS = frozenset({"name", "id", "run", "working-directory"})

# **CI 전용 step 은 id 마다 받는 꼴을 든다**(등식). 이 표가 CI 전용 id 집합의 **단일 출처**다 —
# 두 벌로 두면 갈린다. `run` 이 없는 step(체크아웃·툴체인·업로드)은 애초에 열에 들지 않으므로
# 표지를 붙이지 않는다.
CI_ONLY_STEPS: dict[str, dict[str, frozenset[str]]] = {
    "check": {
        "ci-only-install-buf": frozenset({"name", "id", "run"}),
        "ci-only-s20-condition": frozenset({"name", "id", "env", "run"}),
        "ci-only-web-install": frozenset({"name", "id", "if", "run", "working-directory"}),
        "ci-only-playwright-deps": frozenset({"name", "id", "if", "run", "working-directory"}),
        "ci-only-one-command-check": frozenset({"name", "id", "if", "run"}),
    },
    "ml-engine": {},
    "web": {
        "ci-only-playwright-deps": frozenset({"name", "id", "run"}),
    },
}
CI_ONLY_IDS: dict[str, frozenset[str]] = {
    job: frozenset(steps) for job, steps in CI_ONLY_STEPS.items()
}

# 절 머리 앞의 줄(주석·빈 줄 뺀 전부). 글자로 든다.
SCRIPT_PREAMBLE: tuple[str, ...] = (
    "set -euo pipefail",
    'REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"',
    'ONE_COMMAND_SELF="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/$(basename "${BASH_SOURCE[0]}")"',
    'cd "$REPO_ROOT"',
    'ONE_COMMAND_END_STEP="완료 — Kotlin 전건 + Python 전건 + web 전건 통과"',
    'if [ -z "${ONE_COMMAND_STEP_FILE:-}" ]; then',
    '  ONE_COMMAND_STEP_FILE="$(mktemp "${TMPDIR:-/tmp}/one-command-step.XXXXXX")"',
    "  export ONE_COMMAND_STEP_FILE",
    '  export ONE_COMMAND_OUTER_PID="$$"',
    "  _inner_rc=0",
    '  bash "$ONE_COMMAND_SELF" || _inner_rc=$?',
    '  _last_step="$(cat "$ONE_COMMAND_STEP_FILE" 2>/dev/null || true)"',
    '  rm -f "$ONE_COMMAND_STEP_FILE"',
    '  [ "$_inner_rc" = 0 ] || exit "$_inner_rc"',
    '  if [ "$_last_step" != "$ONE_COMMAND_END_STEP" ]; then',
    '    echo "전건이 끝 단계에 닿지 못한 채 0 으로 끝났다 — 마지막으로 돈 단계:'
    ' ${_last_step:-<없음>}" >&2',
    "    exit 1",
    "  fi",
    "  exit 0",
    "fi",
    "_step() {",
    '  if [ -n "${ONE_COMMAND_OUTER_PID:-}" ]; then',
    '    _now_parent="$(awk \'$1 == "PPid:" { print $2 }\' "/proc/$$/status" 2>/dev/null || true)"',
    '    if [ "$_now_parent" != "$ONE_COMMAND_OUTER_PID" ]; then',
    '      echo "바깥 실행(PID ${ONE_COMMAND_OUTER_PID})이 더 이상 내 부모가 아니다 — 지금의 부모:'
    ' ${_now_parent:-<읽지 못함>}. 끝 증인이 설 수 없어 여기서 멈춘다" >&2',
    "      exit 1",
    "    fi",
    "  fi",
    "  printf '%s\\n' \"$1\" > \"$ONE_COMMAND_STEP_FILE\"",
    '  echo ""',
    '  echo "== one-command-check: $1 =="',
    "}",
)

# 받는 `cd` 는 저장소 뿌리와 그 아래 한 단계뿐이다. 그 밖은 판정 불가.
CD_TARGETS: dict[str, str] = {
    'cd "$REPO_ROOT"': ".",
    'cd "$REPO_ROOT/ml-engine"': "ml-engine",
    'cd "$REPO_ROOT/web"': "web",
}
_CD_SHAPE = re.compile(r"(?:^|[(;&|]\s*)cd\s")
# 단계 머리 출력의 **닫힌 꼴 전체 일치**. 앞 판은 접두(`_step ` 으로 시작)로 버렸고, 그래서 그 줄에
# 세미콜론으로 붙인 무엇(`exit 0` · `trap` · `set +e` · `cd` · 스크립트에만 있는 명령)과 그 함수의
# 재정의가 전부 지나갔다(verifier F-1 — 여섯 꼴이 전부 exit 0 이었고 스텁 실행에서 거동까지 갈렸다).
# 치환 · 역따옴표 · 역슬래시 · 세미콜론이 설 자리가 없는 리터럴 하나만 받는다.
_STEP_HEADER = re.compile(r'_step "[^"$`\\;]*"')  # `fullmatch` 로만 쓴다 — 앵커를 겹치지 않는다

# D-1 의 조건 — 글자로 든다.
CONDITION_JOB = "check"
CONDITION_STEP_ID = "ci-only-s20-condition"
# 출력 이름(`full`)은 따로 들지 않는다 — 아래 조건식과 쓰기 줄의 글자 안에 들어 있다.
CONDITION_IF = "${{ steps.ci-only-s20-condition.outputs.full == 'true' }}"
CONDITION_IF_USES = 4  # S-20 과 **그것만을 위한 전제 셋**(Node 툴체인 · web 설치 · 브라우저 apt)
# **조건 step 의 `env` 와 `run` 을 글자로 든다**(D-9). 앞 판은 그 블록에서 두 줄과 쓰기 줄 집합만
# 들었고, 그 밖은 열려 있었다 — `case` 바로 뒤에 `*) ;;` 한 가지를 끼우거나 `changed=""` 한 줄이면
# **어떤 PR 도 전건을 돌지 않는데** exit 0 이었다(code-review M-1). 고칠 자리가 둘이 되는 것이 값이다.
CONDITION_ENV: dict[str, str] = {
    "EVENT_NAME": "${{ github.event_name }}",
    "BASE_SHA": "${{ github.event.pull_request.base.sha }}",
}
CONDITION_RUN = """set -euo pipefail
if [ "$EVENT_NAME" != pull_request ]; then
  echo "full=true" >> "$GITHUB_OUTPUT"
  echo "이벤트가 ${EVENT_NAME} 다 — S-20 을 통째로 돈다"
  exit 0
fi
[ -n "${BASE_SHA:-}" ] \\
  || { echo "PR 의 base SHA 가 비었다 — 바뀐 경로를 셈할 수 없다(판정 불가)" >&2; exit 1; }
git cat-file -e "${BASE_SHA}^{commit}" 2>/dev/null \\
  || { echo "base 커밋을 읽지 못했다: ${BASE_SHA}(판정 불가)" >&2; exit 1; }
changed="$(git diff --name-only --no-renames "${BASE_SHA}...HEAD" --)"
full=false
while IFS= read -r path; do
  case "$path" in
    tools/one-command-check.sh | .github/workflows/ci.yml | tools/one-command-parity.py)
      full=true
      ;;
  esac
done <<< "$changed"
echo "full=${full}" >> "$GITHUB_OUTPUT"
echo "S-20 통째로 돌기: ${full} (base ${BASE_SHA})"
"""

# 든 글자를 **돌려서** 재는 입력들(수는 아래 `CONDITION_CASE_COUNT` 한 자리에만 적는다). 「그 step 을
# 한 번 손으로 재서 evidence 에 적는다」로는 회귀를
# 막지 못하고(그 측정은 세션과 함께 죽는다), 「틀리면 main 의 run 이 증인」은 PR 갈래에 거짓이다 —
# main 의 push 는 늘 통째로 도는 갈래만 지난다. 선례: 밖의 감시 술어를 fixture 로 재는 가드(S-20z4).
# (이벤트, 바꾼 경로 또는 특수 입력, 기대 종료 코드, 기대 출력)
CONDITION_CASES: tuple[tuple[str, str, int | str, str], ...] = (
    ("push", "", 0, "true"),
    ("schedule", "", 0, "true"),  # 모르는 이벤트 — 통째로 도는 쪽
    ("pull_request", "README.md", 0, "false"),
    ("pull_request", "tools/one-command-check.sh", 0, "true"),
    ("pull_request", ".github/workflows/ci.yml", 0, "true"),
    ("pull_request", "tools/one-command-parity.py", 0, "true"),
    ("pull_request", "@rename:tools/one-command-parity.py", 0, "true"),
    ("pull_request", "@no-base", 1, ""),
    ("pull_request", "@bad-base", 1, ""),
    # 실제 PR 체크아웃은 **병합 커밋**(첫 부모 = base)이다 — 위 입력들은 전부 선형 이력이라, 바뀐 경로를
    # 그 꼴에서 달리 세는 고침(예: `diff-tree … HEAD`)이 선형에서만 맞고 지나갔다(verifier R2-3 J1).
    ("pull_request", "@merge:tools/one-command-check.sh", 0, "true"),
    # base 는 읽히는 커밋인데 HEAD 와 **공통 조상이 없다** — 바뀐 경로 셈의 실패를 삼키는 고침
    # (`… || true`)이 이 입력에서 드러난다(J2). 종료 코드는 git 이 정하므로 「0 이 아님」으로 든다.
    ("pull_request", "@no-merge-base", "!0", ""),
)
# 자기 대조의 **든 수** — 줄이면 통과 문면이 아니라 판정 불가로 선다(D-12). 수를 **표의 길이로**
# 재면 표를 줄일 때 같이 줄어 항진 단언이 된다(실측: 입력 하나를 지워도 exit 0 이었다) — 그래서
# 글자로 든다. 이 수와 표를 같이 고치는 것은 게이트 자신의 저자이고, 그 자리는 리뷰가 본다.
NEGATIVE_CONTROLS = 19
# 구문 검사의 시간 상한 — 넘으면 판정 불가다(D-29).
SYNTAX_TIMEOUT_SECONDS = 10
CONDITION_CASE_COUNT = 11
S20_COMMAND = "./tools/one-command-check.sh"

# **끝 증인**(chore 2026-12-17) — 그 스크립트의 0 이 「끝 단계까지 돌았다」를 뜻하는지 **돌려서** 잰다.
# 든 머리말 뒤에 지어낸 본문과 끝 단계 줄을 붙여 임시 디렉터리에서 돌리고 종료 코드를 단언한다. 금지할
# 줄을 세지 않는다 — 재는 것은 「마지막으로 돈 단계 머리가 끝 단계인가」 하나이고, 재는 자리가 그 셸의
# **밖**이라 안에서 일어난 일의 종류에 매이지 않는다. 지어낸 본문은 이 게이트의 상수다 — PR 의 글자를
# 돌리지 않는다. (이름, 지어낸 본문 또는 특수 입력, 기대 종료 코드). `!0` 은 「0 이 아님」이다.
END_WITNESS_CASES: tuple[tuple[str, str, int | str], ...] = (
    # **비공허 대조** — 이것이 0 이 아니면 아래 전부가 공허하다.
    ("본문이 아무것도 안 함", ":", 0),
    ("본문 중간의 종료(0)", "exit 0", 1),
    ("프로세스 바꿔치기", "exec true", 1),
    ("실행 끄기", "set -n", 1),
    ("오류 덫이 0 으로 끝냄 + 실패", "trap 'exit 0' ERR\nfalse", 1),
    ("단계 머리 함수를 종료로 재정의하고 부름", '_step() { exit 0; }\n_step "재정의"', 1),
    ("끝 단계 줄이 없음", "@no-end", 1),
    ("본문이 실패", "false", "!0"),
    # 바깥은 안의 코드를 **바꾸지 않는다** — 실패를 1 로 접으면 이 입력이 드러낸다.
    ("본문이 특정 코드로 종료", "exit 42", 42),
    # wheel 단계의 꼴 — 안의 종료 덫과 증인이 다투지 않는다(같은 셸의 종료 덫으로 재는 길을 고르지
    # 않은 까닭이다. 셸에 종료 덫은 하나다).
    (
        "종료 덫을 거는 본문(wheel 단계의 꼴)",
        '_probe="$(mktemp -d "${TMPDIR:-/tmp}/one-command-witness.XXXXXX")"\n'
        "trap 'rmdir \"$_probe\"' EXIT",
        0,
    ),
    # D-6 — 바깥이 사라진 뒤의 거동을 **시간에 매이지 않게** 잰다(실제로 바깥에만 신호를 보내는 꼴은
    # 여기 넣지 않는다 — 시간에 매인 단언은 붉은 날이 생긴다). 안 실행을 직접 띄우되 「바깥의 PID」로
    # 부모가 아닌 값을 준다 → 첫 단계 머리에서 멈춰야 한다(그 파일에 아무것도 쓰이지 않는다).
    ("부모가 아닌 PID 로 직접 띄운 안 실행", "@wrong-parent", 1),
)
END_WITNESS_CASE_COUNT = 11
# 하네스 한 입력의 시간 상한 — 넘으면 판정 불가다(D-3).
END_WITNESS_TIMEOUT_SECONDS = 10
# 「바깥의 PID」 자리에 주는 **부모가 아닌 값** — 어떤 프로세스의 부모도 될 수 없다.
NOT_A_PARENT_PID = "0"


class Unmeasurable(Exception):
    """잴 수 없다 — 「어긋났다(1)」가 아니라 「판정 불가(2)」로 나가는 모든 사유."""


class StrictLoader(yaml.SafeLoader):
    """**중복 키를 받지 않는다.** PyYAML 은 같은 키가 둘이면 조용히 마지막을 고르는데, Actions 가
    고르는 값은 그렇지 않을 수 있다 — 그 순간 「파서가 푼 구조가 곧 사실」이라는 이 게이트의 전제가
    깨진다(실측에서 열린 자리: job 에 `defaults:` 를 한 번 더 두면 뒤의 것만 남았다)."""


def _no_duplicate_keys(loader: yaml.SafeLoader, node: yaml.MappingNode, deep: bool = False) -> Any:
    seen = set()
    for key_node, _value in node.value:
        key = loader.construct_object(key_node, deep=deep)
        try:
            duplicate = key in seen
        except TypeError as exc:  # 해시할 수 없는 키 — 읽지 못하는 표기다
            raise Unmeasurable(f"매핑 키를 읽지 못한다: {key!r}") from exc
        if duplicate:
            raise Unmeasurable(f"같은 매핑에 키 {key!r} 가 둘이다 — 어느 값이 서는지 정해지지 않는다")
        seen.add(key)
    return yaml.SafeLoader.construct_mapping(loader, node, deep=deep)


StrictLoader.add_constructor(
    yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG,
    lambda loader, node: _no_duplicate_keys(loader, node),
)


# **줄을 다듬지 않는다**(D-20) — 견주는 줄은 글자 그대로 견준다. 이 글자들은 **분류에만** 쓴다
# (빈 줄 · 주석 · 단계 머리 · `cd` 를 가리는 자리의 앞 들여쓰기). 줄 끝에 이 글자가 있으면 판정 불가다.
TRIM = " \t"
# **게이트가 버리거나 따라가는 줄은 맨 위 층의 명령 자리에 선다**(D-25). 단계 머리 줄(스크립트에만
# 있다)과 `cd` 줄(작업 디렉터리를 옮긴다)을 버리고 따라가도 되는 것은, 앞줄이 명령을 열어 둔 채 끝나지
# 않았고 묶음 · 관 · 반복의 안이 아닐 때뿐이다. 그 전제를 **글자로 세지 않고 bash 에게 묻는다** —
# 앞 판은 줄 끝의 연산자를 글자로 셌고, 연산자 뒤에 주석 하나를 붙이면 술어를 지나갔다(실측: 게이트는
# 초록인데 job 쪽 ruff 는 돌지 않았다). 술어는 문자열이 아니라 구조로 닫는다.
#
# 아래 두 글자 술어만 남긴다 — 둘 다 **넓게 잡는 쪽으로만** 틀린다(그 글자가 있으면 무조건 2):
# 역슬래시로 끝나는 줄과 here-doc 표지. 구문 검사는 입력 끝의 줄 이음을 끝난 것으로 보기 때문이다.


def read_text_as_bash(path: Path, where: str) -> str:
    """**게이트가 읽는 줄 = bash 가 읽는 줄**(D-14).

    파이썬의 universal newlines 와 `str.splitlines()` 는 `\\r` · `\\v` · `\\f` · `\\x1c`~`\\x1e` ·
    `\\x85` · U+2028 · U+2029 에서도 줄을 나눈다. bash 는 **줄바꿈 하나**에서만 나누고 그 글자들을
    보통 낱말 글자로 읽는다. 그 틈으로 스크립트 쪽 명령 숨김(`_step "…"<구분자># ; exit 0`)과 job 쪽
    명령 무력화(`run: "#<구분자>uv run …"`)가 **양방향으로** 지나갔다 — 아홉 꼴이 exit 0 이었고
    스텁 실행에서 외부 호출이 37 에서 11 로 줄었다.

    그래서 ⓐ 줄바꿈 번역 없이 읽고 ⓑ `"\\n"` 하나로만 자르며 ⓒ 받는 글자의 꼴을 단언한다.
    """
    try:
        with open(path, encoding="utf-8", newline="") as handle:
            text = handle.read()
    except (OSError, UnicodeDecodeError) as exc:
        raise Unmeasurable(f"{where}: 파일을 읽지 못한다: {exc}") from exc
    check_chars(text, where)
    return text


def check_line_ends(text: str, where: str) -> None:
    """**줄 끝에 공백 · 탭이 없다**(D-20). 받는 자리는 **스크립트의 줄과 견주는 step 의 `run` 줄**뿐이다
    (D-27) — 워크플로의 그 밖(다른 job · 주석 · CI 전용 step)은 이 게이트가 견주지 않는 글자다.

    bash 에서 줄 끝의 그 글자는 역슬래시 줄 이음을 가른다(`\\` + 줄바꿈은 이음이고 `\\` + 공백 +
    줄바꿈은 이스케이프한 공백 인자다). 다듬은 뒤 견주면 게이트는 그 둘을 같은 줄이라 하고 한쪽에서만
    다음 명령이 삼켜진다 — 다듬기가 바로 「같다고 치는 표」였다.
    """
    for number, raw in enumerate(text.split("\n"), start=1):
        if raw.endswith((" ", "\t")):
            raise Unmeasurable(
                f"{where}:{number}: 줄이 공백·탭으로 끝난다 — bash 에서 그 글자는 역슬래시 줄 이음을"
                " 가른다(다듬어 견주면 게이트가 다른 줄을 같다고 한다)"
            )


def check_chars(text: str, where: str) -> None:
    r"""받는 글자의 꼴 — 줄바꿈 · 탭 · **찍히는 글자**뿐이고, **줄 끝에 공백 · 탭이 없다**(D-14 · D-20).

    찍히는 글자라는 술어가 공백 가운데 들이는 것은 **보통 빈칸 하나**뿐이다 — 탭은 그 술어가 아니라
    위의 명시 가지가 받는다(제어 글자이면서 받는 하나다). `\r` · `\v` · `\f` 는 ASCII 공백이지만 받지
    않는다. 금지 글자를 세는 것이 아니라 **받는 꼴**이다 — 세는 쪽은 다음 구분자가 생기면 다시 열린다.

    **줄 끝의 공백 · 탭도 받지 않는다**: bash 에서 그 글자는 역슬래시 줄 이음을 가른다(`\` + 줄바꿈은
    이음이고 `\` + 공백 + 줄바꿈은 이스케이프한 공백 인자다). 다듬은 뒤 견주면 게이트는 그 둘을 같은
    줄이라 하고 한쪽에서만 다음 명령이 삼켜진다 — 다듬기가 바로 「같다고 치는 표」였다.

    워크플로의 **날 글자**에도 거는 까닭: 이 게이트의 YAML 파서와 Actions 의 파서가 줄을 달리 자를 수
    있다.
    """
    line = 1
    for ch in text:
        if ch == "\n":
            line += 1
            continue
        if ch == "\t" or ch.isprintable():
            continue
        raise Unmeasurable(
            f"{where}:{line}: 게이트와 bash 가 줄을 달리 자를 글자가 있다 "
            f"(U+{ord(ch):04X}) — 받는 글자는 줄바꿈 · 탭 · 찍히는 글자뿐이다"
        )


def _key_names(node: Any, where: str) -> set[str]:
    """매핑의 키 이름 집합. YAML 1.1 이 참거짓으로 읽는 `on` 만 글자로 되돌린다."""
    if not isinstance(node, dict):
        raise Unmeasurable(f"{where}: 매핑이 아니다 — 키를 셀 수 없다")
    names = set()
    for key in node:
        if key is True:
            names.add("on")
        elif isinstance(key, str):
            names.add(key)
        else:
            raise Unmeasurable(f"{where}: 키가 글자가 아니다: {key!r}")
    return names


def _key_violations(where: str, node: Any, allowed: frozenset[str], *, exact: bool) -> list[str]:
    """**받는 꼴**과 견준다 — 든 금지 키는 어긋남(1), 모르는 키는 판정 불가(2)."""
    found = _key_names(node, where)
    extra = found - allowed
    unknown = extra - BANNED_KEYS
    if unknown:
        raise Unmeasurable(
            f"{where}: 이 게이트가 뜻을 재지 못하는 키 {sorted(unknown)} — 받는 꼴 밖이다"
        )
    out = []
    if extra:
        out.append(f"  {where}: 받는 꼴 밖의 키 {sorted(extra)} — 명령은 같은데 돌지 않는 길이 열린다")
    if exact and (missing := allowed - found):
        out.append(f"  {where}: 받는 꼴에서 빠진 키 {sorted(missing)}")
    return out


def _defaults_violations(where: str, node: Any) -> list[str]:
    """job 의 `defaults` 는 작업 디렉터리 하나만 든다 — 셸이 생기면 모르는 키로 선다(판정 불가)."""
    if node is None:
        return []
    out = _key_violations(f"{where} 의 defaults", node, JOB_DEFAULTS_KEYS, exact=True)
    return out + _key_violations(
        f"{where} 의 defaults.run", node.get("run"), JOB_DEFAULTS_RUN_KEYS, exact=True
    )


def _run_lines(text: str, where: str) -> list[str]:
    """명령 줄만 남긴다 — 빈 줄과 주석은 명령이 아니다. 자르는 자리는 줄바꿈 하나뿐이고(D-14),
    **줄은 다듬지 않는다**(D-20 — 줄 끝의 공백·탭은 글자 꼴 단언이 이미 막았다)."""
    lines = []
    for number, raw in enumerate(text.split("\n"), start=1):
        body = raw.strip(TRIM)
        if not body or body.startswith("#"):
            continue
        check_one_command(raw, f"{where}:{number}")
        lines.append(raw)
    return lines


def check_one_command(line: str, where: str) -> None:
    """넓게 잡는 쪽으로만 틀리는 두 글자 술어(D-25 ⓒ) — 나머지는 구문 검사가 든다."""
    body = line.strip(TRIM)
    if body.endswith("\\"):
        raise Unmeasurable(f"{where}: 견주는 줄이 역슬래시로 끝난다 — 줄 이음 없이 적어라: {body}")
    if "<<" in body:
        raise Unmeasurable(f"{where}: 견주는 줄에 here-doc 표지가 있다 — 그 꼴은 받지 않는다: {body}")


def check_syntax(text: str, where: str) -> None:
    """**bash 가 보기에 끝난 프로그램인가**를 묻는다(D-25) — 실행하지 않는 구문 검사다.

    돌리지 않는다: `-n` 은 읽고 문법만 본다. 환경을 비우고(실행 경로와 로캘만) 입력을 **표준 입력**으로
    넘긴다 — 임시 파일도, 셸 문면에 끼워 넣기도 하지 않는다. bash 를 띄울 수 없거나 시간 상한을 넘으면
    **판정 불가**다(재지 못한 것은 통과가 아니다).

    「표준 오류가 비지 않으면 2」는 **겹친 방어**이고 자기 대조가 없다(그 조건만 지우면 통과한다 —
    verifier F-C). 그 조건만 서는 입력(종료 코드는 0 인데 경고가 찍히는 꼴)은 here-doc 의 글자 술어가
    먼저 받으므로 고치지 않고 사실로 적는다.
    """
    try:
        done = subprocess.run(
            ["bash", "-n"],
            input=text,
            capture_output=True,
            text=True,
            check=False,
            env={"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LC_ALL": "C"},
            # `bash -n` 은 읽고 문법만 보고 `input=` 이 표준 입력을 닫으므로 막힐 까닭이 없다. 그래도
            # 상한을 둔다 — **실행 경로에 선 것이 그 bash 라는 보장이 게이트에 없다**(PATH 는 부르는
            # 쪽의 것이다). 넘으면 판정 불가다(매달린 게이트는 초록도 붉음도 아니다).
            timeout=SYNTAX_TIMEOUT_SECONDS,
        )
    except subprocess.TimeoutExpired as exc:
        raise Unmeasurable(
            f"{where}: 구문 검사가 {SYNTAX_TIMEOUT_SECONDS} 초 안에 끝나지 않았다 — 재지 못했다"
        ) from exc
    except OSError as exc:
        raise Unmeasurable(f"{where}: bash 를 띄우지 못해 구문을 재지 못했다: {exc}") from exc
    if done.returncode != 0 or done.stderr:
        first = done.stderr.strip().split("\n")[0]
        raise Unmeasurable(
            f"{where}: bash 가 보기에 끝나지 않은 프로그램이다(구문 검사 {done.returncode}) — {first}"
        )


def _workdir(value: Any, where: str) -> str:
    if value is None:
        return "."
    if not isinstance(value, str):
        raise Unmeasurable(f"{where}: working-directory 가 문자열이 아니다: {value!r}")
    check_chars(value, f"{where} 의 working-directory")
    if "${{" in value:
        raise Unmeasurable(f"{where}: working-directory 가 식이다 — 파서가 풀지 못한다: {value}")
    if value.startswith("/"):
        raise Unmeasurable(f"{where}: working-directory 가 절대 경로다: {value}")
    norm = posixpath.normpath(value)
    if norm == ".." or norm.startswith("../"):
        raise Unmeasurable(f"{where}: working-directory 가 저장소 밖이다: {value}")
    return norm


class CiSide:
    """`ci.yml` 에서 읽은 것 — 열 · 찾은 CI 전용 id · 조건의 자리."""

    def __init__(self, path: Path) -> None:
        # 날 글자를 먼저 본다 — 파서에 넘기기 전에 받는 꼴을 단언한다(D-14).
        raw = read_text_as_bash(path, str(path))
        try:
            doc = yaml.load(raw, Loader=StrictLoader)
        except yaml.YAMLError as exc:
            raise Unmeasurable(f"{path}: 워크플로를 읽지 못한다: {exc}") from exc
        if not isinstance(doc, dict) or not isinstance(doc.get("jobs"), dict):
            raise Unmeasurable(f"{path}: jobs 매핑이 없다")

        self.columns: dict[str, Column] = {}
        # **목록으로** 모은다(D-17) — 집합으로 모으면 한 job 안의 같은 id 둘이 접혀 보이지 않고,
        # 그것이 게이트를 고치지 않고 임의의 CI 전용 `run` step 하나를 들이는 길이었다.
        self.ci_only: dict[str, list[str]] = {}
        self.violations: list[str] = []
        self.if_uses = 0
        self.condition_run: str | None = None
        self.condition_env: Any = None
        self.s20_steps: list[dict[str, Any]] = []
        # **차례**(D-15) — 조건 step 의 자리와 그 출력을 읽는 step 들의 자리. Actions 의 `steps` 문맥은
        # **이미 돈 step 만** 담으므로, 조건 step 이 뒤로 가면 네 조건식이 빈 문자열을 읽어 거짓이 되고
        # **모든 이벤트에서** S-20 과 전제 셋이 조용히 건너뛰어진다(verifier R2-2 — 옮기기만 하면 됐다).
        self.condition_index: int | None = None
        self.reader_indices: list[int] = []

        # 뿌리의 키 집합은 지금 있는 것과 같아야 한다 — 워크플로 수준 `defaults` 가 생기면 모르는
        # 키로 선다(앞 판은 그 자리의 셸만 보았다).
        self.violations += _key_violations(f"{path} 뿌리", doc, WORKFLOW_ROOT_KEYS, exact=True)

        for job_name, _head in SECTION_HEADS:
            job = doc["jobs"].get(job_name)
            if not isinstance(job, dict):
                raise Unmeasurable(f"{path}: job {job_name} 이 없다")
            where = f"job {job_name}"
            self.violations += _key_violations(where, job, JOB_KEYS, exact=False)
            self.violations += _defaults_violations(where, job.get("defaults"))
            steps = job.get("steps")
            if not isinstance(steps, list) or not steps:
                raise Unmeasurable(f"{path}: job {job_name} 의 steps 가 목록이 아니다")
            self._read_job(path, job_name, job, steps)

    def _read_job(
        self, path: Path, job_name: str, job: dict[str, Any], steps: list[Any]
    ) -> None:
        job_wd = ((job.get("defaults") or {}).get("run") or {}).get("working-directory")
        column: Column = []
        ci_only: list[str] = []
        for index, step in enumerate(steps):
            where = f"{path}: job {job_name} 의 step {index}"
            if not isinstance(step, dict):
                raise Unmeasurable(f"{where}: 매핑이 아니다")
            step_id = step.get("id")
            if step_id is not None and not isinstance(step_id, str):
                raise Unmeasurable(f"{where}: id 가 문자열이 아니다: {step_id!r}")
            # `if: false` 는 YAML 의 참거짓이라 문자열이 아니다 — 그래도 **그 키가 있다는 것**을
            # 받는 키의 집합(D-8)이 막는다(꼴이 아니라 자리). 든 조건식은 글자가 같을 때만 센다.
            if step.get("if") == CONDITION_IF:
                self.if_uses += 1
                if job_name == CONDITION_JOB:
                    self.reader_indices.append(index)
            if job_name == CONDITION_JOB and step_id == CONDITION_STEP_ID:
                self.condition_index = index
            is_ci_only = bool(step_id) and step_id.startswith(CI_ONLY_PREFIX)
            if is_ci_only:
                ci_only.append(step_id)
                # **id 마다 받는 꼴**을 등식으로. 표에 없는 id 는 아래 집합 등식이 받는다.
                held = CI_ONLY_STEPS[job_name].get(step_id)
                if held is not None:
                    self.violations += _key_violations(where, step, held, exact=True)
            if step_id == CONDITION_STEP_ID:
                run = step.get("run")
                if not isinstance(run, str):
                    raise Unmeasurable(f"{where}: 조건 step 에 run 이 없다")
                self.condition_run = run
                self.condition_env = step.get("env")
            if "run" not in step:
                continue
            run = step["run"]
            if not isinstance(run, str):
                raise Unmeasurable(f"{where}: run 이 문자열이 아니다")
            # **풀어낸 값에도 같은 꼴을 건다**(D-14 ⓑ) — 날 글자가 `\r` 같은 YAML 이스케이프면 파일은
            # 찍히는 글자뿐인데 푼 값이 아니다. 견주지 않는 CI 전용 step 의 `run` 도 함께 본다.
            check_chars(run, f"{where} 의 run")
            if run.strip(TRIM) == S20_COMMAND:
                self.s20_steps.append(step)
            if is_ci_only:
                continue
            self.violations += _key_violations(where, step, COMPARED_STEP_KEYS, exact=False)
            # 견주는 step 의 `run` 에만 거는 둘(D-25 ⓑ · D-27): 줄 끝 공백·탭과 **끝난 프로그램인가**.
            check_line_ends(run, f"{where} 의 run")
            check_syntax(run, f"{where} 의 run")
            workdir = _workdir(step.get("working-directory", job_wd), where)
            column += [(workdir, line) for line in _run_lines(run, f"{where} 의 run")]
        self.columns[job_name] = column
        self.ci_only[job_name] = ci_only


def script_columns(path: Path) -> tuple[dict[str, Column], list[str]]:
    text = read_text_as_bash(path, str(path))
    check_line_ends(text, str(path))
    raw_lines = text.split("\n")

    heads = {head: name for name, head in SECTION_HEADS}
    order = [name for name, _head in SECTION_HEADS]
    columns: dict[str, Column] = {name: [] for name in order}
    preamble: list[str] = []
    seen: list[str] = []
    section: str | None = None
    workdir = "."
    last_step: str | None = None  # **마지막으로 버린 단계 머리의 이름**(D-7)

    for number, raw in enumerate(raw_lines, start=1):
        line = raw  # **다듬지 않는다**(D-20) — 분류에만 아래 `body` 를 쓴다
        body = line.strip(TRIM)
        if body in heads:
            section = heads[body]
            seen.append(section)
            continue
        if not body or body.startswith("#"):
            continue
        if section is None:
            # 들여쓰기까지 든다 — 열의 명령 줄과 같은 꼴로 비교한다.
            preamble.append(line)
            continue
        if body in CD_TARGETS:
            # **앞이 끝난 프로그램일 때만** 작업 디렉터리를 따라간다(D-25 ⓐ) — 앞줄이 명령을 열어 둔
            # 채 끝나지 않았거나 묶음·관·반복의 안이면 bash 에서 이 줄의 뜻이 다르다.
            check_syntax("\n".join(raw_lines[: number - 1]), f"{path}:{number} 앞")
            workdir = CD_TARGETS[body]
            continue
        if _STEP_HEADER.fullmatch(body):
            # 같은 사유로, 버리기 전에 **앞이 끝난 프로그램인가**를 묻는다(D-25 ⓐ).
            check_syntax("\n".join(raw_lines[: number - 1]), f"{path}:{number} 앞")
            # 버리기 전에 **이름을 든다**(D-7) — 끝 증인이 견주는 이름이 머리말 쪽에만 있으면, 이 줄을
            # 한 자리만 고친 저자는 게이트의 초록을 보고 전건의 끝에서야 붉음을 본다.
            last_step = body[len('_step "') : -1]
            continue
        if _CD_SHAPE.search(body):
            raise Unmeasurable(f"{path}:{number}: 이 게이트가 읽지 못하는 cd 꼴 — {body}")
        check_one_command(line, f"{path}:{number}")
        columns[section].append((workdir, line))

    if seen != order:
        raise Unmeasurable(f"{path}: 절 머리가 {order} 차례로 한 번씩 있어야 한다 — 찾은 것: {seen}")
    violations = []
    if tuple(preamble) != SCRIPT_PREAMBLE:
        violations.append(
            "  스크립트 머리말이 이 게이트가 든 것과 다르다 — 절 밖의 줄은 어느 job 도 돌지 않는다:\n"
            + "\n".join(difflib.ndiff(list(SCRIPT_PREAMBLE), preamble))
        )
    # **끝 단계의 이름은 한 자리다**(D-7) — 그 이름은 머리말이 글자로 들고, 실행 때 증인이 견주는 것은
    # **마지막으로 돈 단계 머리**다. 그래서 스크립트의 마지막 단계 머리 줄이 그 이름이어야 한다. 이 줄이
    # 없거나 다르면 전건은 **끝에서** 1 로 끝난다(닫힌 쪽) — 그 붉음을 18 분 뒤가 아니라 여기서 낸다.
    end_step = _end_step_name(SCRIPT_PREAMBLE)
    if last_step != end_step:
        violations.append(
            "  스크립트의 마지막 단계 머리 줄이 머리말이 든 끝 단계의 이름이 아니다 — "
            f"찾음 {last_step!r} · 듦 {end_step!r}"
            "(그대로 두면 전건이 끝 단계에 닿지 못한 채 0 으로 끝났다며 1 로 끝난다)"
        )
    return columns, violations


def _column_diff(name: str, ci: Column, script: Column) -> list[str]:
    lines = []
    matcher = difflib.SequenceMatcher(a=[repr(x) for x in ci], b=[repr(x) for x in script])
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == "equal":
            continue
        lines += [f"  {name}: job 에만 {x}" for x in ci[i1:i2]]
        lines += [f"  {name}: 스크립트에만 {x}" for x in script[j1:j2]]
    if lines:
        # 이 게이트는 「job 에만 있는 줄」을 붉혀 **스크립트에 같은 줄을 넣도록 유도한다**. 그 유도가
        # 조용히 덜 도는 꼴을 만들 수 있다(머리말 「막지 않는 것」의 **그 항목** — 번호가 아니라
        # 이름으로 가리킨다: 「조용히 덜 도는 꼴」) — 그래서 물음을 함께 찍는다. 그 물음의 앞쪽(거기서
        # 끝내는가)은 이제 끝 증인이 받지만 **뒤쪽(뒤 명령의 거동을 바꾸는가)은 여전히 받지 않는다** —
        # 그래서 줄을 줄이지 않는다.
        lines.append(
            "  두 쪽에 같은 줄을 넣기 전에: 그 줄이 스크립트를 거기서 끝내거나 뒤 명령의 거동을 바꾸는가"
        )
    return lines


def _condition_violations(ci: CiSide) -> list[str]:
    lines = []
    if ci.condition_run is None:
        lines.append(f"  job {CONDITION_JOB} 에 조건 step({CONDITION_STEP_ID})이 없다")
    else:
        if ci.condition_run != CONDITION_RUN:
            lines.append(
                "  조건 step 의 run 이 이 게이트가 든 글자와 다르다:\n"
                + "\n".join(
                    difflib.ndiff(CONDITION_RUN.split("\n"), ci.condition_run.split("\n"))
                )
            )
        if ci.condition_env != CONDITION_ENV:
            lines.append(
                f"  조건 step 의 env 가 든 것과 다르다 — 찾음 {ci.condition_env!r} · 듦 {CONDITION_ENV!r}"
            )
    # **차례**(D-15) — 조건 step 은 그 출력을 읽는 step 넷 **모두의 앞**이다. 뒤로 옮기기만 하면 네
    # 조건식이 아직 돌지 않은 step 을 가리켜 빈 문자열이 되고, 모든 이벤트에서 S-20 이 사라진다.
    if ci.condition_index is not None and ci.reader_indices:
        late = [index for index in ci.reader_indices if index < ci.condition_index]
        if late:
            lines.append(
                f"  조건 step 의 자리({ci.condition_index})가 그 출력을 읽는 step {late} 보다 뒤다 — "
                "아직 돌지 않은 step 의 출력은 빈 문자열이라 조건이 거짓이 된다"
            )
    if ci.if_uses != CONDITION_IF_USES:
        lines.append(
            f"  조건식을 든 step 이 {ci.if_uses} 개다 — {CONDITION_IF_USES} 이어야 한다({CONDITION_IF})"
        )
    if len(ci.s20_steps) != 1:
        lines.append(f"  `{S20_COMMAND}` 를 부르는 step 이 {len(ci.s20_steps)} 개다 — 하나여야 한다")
    elif ci.s20_steps[0].get("if") != CONDITION_IF:
        lines.append(f"  S-20 을 부르는 step 의 if 가 든 조건식이 아니다: {ci.s20_steps[0].get('if')!r}")
    return lines


def compare(workflow: Path, script: Path) -> tuple[int, list[str], int]:
    """**본 판정을 내는 단 하나의 경로.** 음성 대조도 이 함수를 지난다."""
    ci = CiSide(workflow)
    script_side, violations = script_columns(script)
    violations += ci.violations
    counted = 0
    for name, _head in SECTION_HEADS:
        left, right = ci.columns[name], script_side[name]
        if not left or not right:
            raise Unmeasurable(f"{name}: 한쪽 열이 비었다 — 등식이 공허하다")
        counted += len(left)
        violations += _column_diff(name, left, right)
        found = ci.ci_only[name]
        if len(found) != len(set(found)):
            raise Unmeasurable(
                f"{name}: 한 job 에 같은 CI 전용 id 가 둘이다 — {sorted(found)}"
                "(든 꼴이 어느 step 의 것인지 정해지지 않는다)"
            )
        if sorted(found) != sorted(CI_ONLY_IDS[name]):
            violations.append(
                f"  {name}: CI 전용 id 집합이 든 것과 다르다 — 찾음 {sorted(found)}"
                f" · 듦 {sorted(CI_ONLY_IDS[name])}"
            )
    violations += _condition_violations(ci)
    return (1 if violations else 0, violations, counted)


def _planted(
    workflow: Path,
    script: Path,
    doc: dict[str, Any] | None = None,
    script_text: str | None = None,
    preamble: tuple[str, ...] | None = None,
) -> int:
    with tempfile.TemporaryDirectory() as tmp:
        if doc is not None:
            workflow = Path(tmp) / "ci.yml"
            workflow.write_text(yaml.safe_dump(doc, allow_unicode=True), encoding="utf-8")
        if script_text is not None:
            script = Path(tmp) / "one-command-check.sh"
            script.write_text(script_text, encoding="utf-8")
        try:
            if preamble is not None:
                # **머리말을 심는 대조는 등식이 아니라 거동 하네스를 지난다**(D-4) — 그 하네스가 멈춰
                # 서야(판정 불가) 끝 증인의 입력 열이 공허하지 않다. 멈추지 않으면 0 이 돌아가 심는
                # 쪽의 기대와 달라진다.
                end_witness_behaviour(preamble)
                return 0
            return compare(workflow, script)[0]
        except Unmeasurable:
            # 심은 입력에 대해서는 **판정 불가도 기대할 수 있는 결과**다(받는 꼴 자체가 정해지지 않는
            # 심기). 그래서 맨 위가 낼 코드로 옮겨 심는 쪽의 기대와 견준다 — 종료 코드 계약(D-16)을
            # 바꾸는 자리가 아니다.
            return 2


def negative_control(workflow: Path, script: Path) -> list[int]:
    """**호출 자리까지** 받는 음성 대조 — 심은 입력을 본 판정과 **같은 `compare`** 에 준다.

    선례(`workflow-action-pins-parity.py`)의 교훈 그대로다: 비교 함수만 지키는 단언은 발화하지
    않는다. 심기는 **파서가 푼 구조**에 한다 — step 이름·주석의 글자에 매이지 않는다. 돈 대조의
    **돈 대조의 종료 코드 목록**을 돌려주고, 그 수가 든 수와 다르면 부르는 쪽이 멈춘다(D-12).

    예외를 여기서 감싸지 않는다 — **종료 코드 1 은 어긋남 판정 한 자리에서만** 나고, 그 밖의 모든
    예외는 `main` 맨 위 한 자리가 2 로 받는다(D-16). 함수마다 묶음을 달면 새로 더한 함수에서 그
    계약이 조용히 빠진다(실측: 거동 하네스는 git 이 없으면 traceback 과 1 이었다).
    """

    def _load() -> dict[str, Any]:
        return yaml.safe_load(workflow.read_text(encoding="utf-8"))

    def _first_compared(doc: dict[str, Any], job: str) -> dict[str, Any]:
        for step in doc["jobs"][job]["steps"]:
            if "run" in step and not str(step.get("id", "")).startswith(CI_ONLY_PREFIX):
                return step
        raise Unmeasurable(f"음성 대조 — {job} 에 견주는 step 이 없다")

    def _by_id(doc: dict[str, Any], job: str, step_id: str) -> dict[str, Any]:
        for step in doc["jobs"][job]["steps"]:
            if step.get("id") == step_id:
                return step
        raise Unmeasurable(f"음성 대조 — {job} 에 step {step_id} 가 없다")

    def _s20(doc: dict[str, Any]) -> dict[str, Any]:
        for step in doc["jobs"][CONDITION_JOB]["steps"]:
            if isinstance(step.get("run"), str) and step["run"].strip(TRIM) == S20_COMMAND:
                return step
        raise Unmeasurable("음성 대조 — S-20 을 부르는 step 이 없다")

    # (이름, 심은 워크플로, 심은 스크립트, 심은 머리말, 기대 코드). 대부분 1(어긋남)이고, 받는 꼴
    # 자체가 정해지지 않는 심기와 **거동 하네스를 지나는 심기**는 2(판정 불가)다.
    plants: list[
        tuple[str, dict[str, Any] | None, str | None, tuple[str, ...] | None, int]
    ] = []

    # ① job 에만 명령을 더한다 → 열이 달라야 한다.
    doc = _load()
    step = _first_compared(doc, "ml-engine")
    step["run"] = str(step["run"]).rstrip("\n") + "\n심은 줄\n"
    plants.append(("job 에만 더한 명령", doc, None, None, 1))

    # ② 견주는 step 에 CI 전용 표지를 붙인다 → 열에서 빠지고 든 집합과도 달라야 한다.
    doc = _load()
    _first_compared(doc, "web")["id"] = f"{CI_ONLY_PREFIX}심은표지"
    plants.append(("견주는 step 에 붙인 CI 전용 표지", doc, None, None, 1))

    def _condition(doc: dict[str, Any]) -> dict[str, Any]:
        return _by_id(doc, CONDITION_JOB, CONDITION_STEP_ID)

    # ③~⑥ **같은 꼴 넷은 표로 접는다** — (이름, 고를 step, 키, 값). 조건 step 과 S-20 호출 step 을
    #     건너뛰거나 삼키게 만드는 길이고, 받는 키의 집합이 받는다. 앞 둘·셋째는 출력이 빈 채로 넘어가
    #     main 의 push 에서도 S-20 이 사라지는 길이고, 넷째는 전건이 붉어도 job 이 초록인 길이다
    #     (= 안 돌린 게이트).
    for name, pick, key, value in (
        ("언제나 거짓으로 바꾼 S-20 조건", _s20, "if", "${{ false }}"),
        ("건너뛰게 만든 조건 step", _condition, "if", "${{ false }}"),
        ("실패를 삼키게 만든 조건 step", _condition, "continue-on-error", True),
        ("실패를 삼키게 만든 S-20 호출", _s20, "continue-on-error", True),
    ):
        doc = _load()
        pick(doc)[key] = value
        plants.append((name, doc, None, None, 1))

    # ⑦ 조건 step 의 `run` 에 가지를 하나 끼운다(첫 매치가 이기므로 경로 셋이 영원히 안 맞는다).
    doc = _load()
    condition = _condition(doc)
    condition["run"] = str(condition["run"]).replace(
        '  case "$path" in\n', '  case "$path" in\n    *) ;;\n', 1
    )
    plants.append(("경로 셋을 영원히 비키는 가지", doc, None, None, 1))

    # ⑧ 조건 step 을 그 출력을 읽는 step **뒤로 옮긴다**(D-15) — 옮기기만 하면 네 조건식이 아직 돌지
    #    않은 step 을 가리켜 빈 문자열이 되고, 모든 이벤트에서 S-20 이 조용히 사라지던 길이다.
    doc = _load()
    steps = doc["jobs"][CONDITION_JOB]["steps"]
    moved = [s for s in steps if s.get("id") == CONDITION_STEP_ID]
    if len(moved) != 1:
        raise Unmeasurable(f"음성 대조 — 조건 step 이 {len(moved)} 개다")
    steps.remove(moved[0])
    steps.append(moved[0])
    plants.append(("출력을 읽는 step 뒤로 옮긴 조건 step", doc, None, None, 1))

    # ⑨ 스크립트의 단계 머리 출력 뒤에 세미콜론으로 명령을 붙인다(D-10 의 축).
    text = script.read_text(encoding="utf-8")
    planted_text = text.replace('\n_step "', '\n_step "심은 줄"; exit 0\n_step "', 1)
    if planted_text == text:
        raise Unmeasurable("음성 대조 — 스크립트에 심을 자리를 찾지 못했다")
    plants.append(("단계 머리 출력 뒤에 붙인 명령", None, planted_text, None, 1))

    # ⑩ 한 job 에 같은 CI 전용 id 를 둘 둔다(D-17) — 목록이 아니라 집합으로 모으면 접혀서
    #    보이지 않고, 임의의 CI 전용 `run` step 하나가 들어온다. 받는 꼴이 어느 step 의
    #    것인지 정해지지 않으므로 **판정 불가(2)** 다.
    doc = _load()
    steps = doc["jobs"]["web"]["steps"]
    twin = _by_id(doc, "web", f"{CI_ONLY_PREFIX}playwright-deps")
    steps.insert(steps.index(twin) + 1, {**twin, "run": 'echo 심은 줄'})
    plants.append(("같은 job 에 둘이 된 CI 전용 id", doc, None, None, 2))

    # ⑪ **줄 끝 공백**(D-20) — 역슬래시 **없는** 줄에 공백 하나. 앞 판의 대조는 줄 이음과 겹쳐 있어
    #    역슬래시 단언이 먼저 2 를 냈고 이 단언을 재지 않았다(verifier R4-2).
    blank_tail = text.replace("\nuv run lint-imports\n", "\nuv run lint-imports \n", 1)
    if blank_tail == text:
        raise Unmeasurable("음성 대조 — 스크립트에 줄 끝 공백을 심을 자리를 찾지 못했다")
    plants.append(("줄 끝 공백 하나", None, blank_tail, None, 2))

    # ⑫ **두 쪽에 같은 줄 이음**을 넣고 그 뒤에 버리는 줄(단계 머리)을 둔다(D-21) — 열은 같은데
    #    bash 에서는 그 버린 줄이 앞 명령의 인자가 된다. 앞 판에서 0 이던 자리다.
    doc = _load()
    ruff = _first_compared(doc, "ml-engine")
    ruff["run"] = "true \\\n" + str(ruff["run"])
    both_script = text.replace(
        '\n_step "Python — ruff (S-2)"', '\ntrue \\\n_step "Python — ruff (S-2)"', 1
    )
    if both_script == text:
        raise Unmeasurable("음성 대조 — 스크립트에 단계 머리 앞 줄 이음을 심을 자리를 찾지 못했다")
    plants.append(("두 쪽에 같은 줄 이음 + 뒤의 버리는 줄", doc, both_script, None, 2))

    # ⑬ **날 글자**에 줄 나눔 구분자를 심는다(D-22) — 글자 꼴 단언 자신의 음성 대조다. 그 단언을
    #    무력화하면 이 대조가 1 을 내지 못해 전체가 판정 불가로 선다.
    raw_planted = text.replace(
        '\n_step "Python — ruff (S-2)"', '\n_step "Python — ruff (S-2)"\r# ; exit 0', 1
    )
    if raw_planted == text:
        raise Unmeasurable("음성 대조 — 스크립트에 날 글자를 심을 자리를 찾지 못했다")
    plants.append(("날 글자에 심은 줄 나눔 구분자", None, raw_planted, None, 2))

    # ⑭ **here-doc 표지**(D-25 ⓒ) — 구문으로는 끝난 프로그램이라 그 글자 술어만 잰다.
    heredoc = text.replace(
        "\nuv run lint-imports\n", "\ncat <<EOF\n심은 줄\nEOF\n", 1
    )
    if heredoc == text:
        raise Unmeasurable("음성 대조 — 스크립트에 here-doc 를 심을 자리를 찾지 못했다")
    plants.append(("here-doc 표지", None, heredoc, None, 2))

    # ⑮ **앞이 끝나지 않았다**(D-25 ⓐ) — 연산자 뒤에 주석을 붙이면 글자 술어는 지나가고 bash 는 다음
    #    줄을 같은 목록의 오른쪽으로 읽는다. 버리는 줄(단계 머리) 앞에 그 꼴을 둔다.
    unfinished = text.replace(
        '\n_step "Python — ruff (S-2)"', '\nfalse && # 심은 주석\n_step "Python — ruff (S-2)"', 1
    )
    if unfinished == text:
        raise Unmeasurable("음성 대조 — 스크립트에 끝나지 않은 앞을 심을 자리를 찾지 못했다")
    plants.append(("버리는 줄 앞이 끝나지 않음", None, unfinished, None, 2))

    # ⑯ **끝나지 않은 step**(D-25 ⓑ) — 견주는 step 의 `run` 이 같은 꼴로 열려 있다.
    doc = _load()
    opened = _first_compared(doc, "ml-engine")
    opened["run"] = str(opened["run"]).rstrip("\n") + "\nfalse && # 심은 주석\n"
    plants.append(("끝나지 않은 견주는 step", doc, None, None, 2))

    # ⑰ **`cd` 줄 앞이 끝나지 않았다**(D-29) — 단계 머리 앞을 재는 가지와 `cd` 앞을 재는 가지는 자리가
    #    다르다. 그 한 줄만 지워도 통과 문면이 그대로였다(verifier F-B).
    before_cd = text.replace(
        '\ncd "$REPO_ROOT/web"', '\nfalse && # 심은 주석\ncd "$REPO_ROOT/web"', 1
    )
    if before_cd == text:
        raise Unmeasurable("음성 대조 — 스크립트에 `cd` 앞 끝나지 않음을 심을 자리를 찾지 못했다")
    plants.append(("`cd` 줄 앞이 끝나지 않음", None, before_cd, None, 2))

    # ⑱ **끝 증인 하네스 자신의 음성 대조**(D-4) — 든 머리말에서 **판정 줄**(안이 0 으로 끝났을 때
    #    마지막으로 돈 단계의 이름을 끝 단계와 견주는 자리)을 무력화한 꼴을 그 하네스에 준다. 그러면
    #    끝 증인의 입력 가운데 「0 으로 끝나지만 끝 단계에 닿지 않는」 꼴들이 전부 0 이 되어야 하고,
    #    게이트는 통과 문면이 아니라 **판정 불가**로 선다. 이 행이 없으면 하네스가 공허해져도 조용하다.
    verdict_line = '  if [ "$_last_step" != "$ONE_COMMAND_END_STEP" ]; then'
    if verdict_line not in SCRIPT_PREAMBLE:
        raise Unmeasurable(
            "음성 대조 — 든 머리말에서 끝 증인의 판정 줄을 찾지 못했다"
            "(머리말과 든 글자를 함께 고쳤으면 이 대조의 앵커도 같이 옮겨라)"
        )
    weakened = tuple(
        "  if false; then" if line == verdict_line else line for line in SCRIPT_PREAMBLE
    )
    plants.append(("판정 줄을 무력화한 든 머리말", None, None, weakened, 2))

    # ⑲ **끝 단계의 이름을 한 자리만 고친다**(D-7) — 그 줄은 버리는 꼴이라 열에 없고 이름은 머리말
    #    쪽에만 글자로 있었다. 앞 판은 이 심기에 **exit 0** 이었고(code-review EW-M-1 실측) 전건은
    #    18 분 뒤 끝에서 붉었다.
    end_line = f'_step "{_end_step_name(SCRIPT_PREAMBLE)}"'
    renamed = text.replace(f"\n{end_line}", '\n_step "심은 끝 이름"', 1)
    if renamed == text:
        raise Unmeasurable("음성 대조 — 스크립트에서 마지막 단계 머리 줄을 찾지 못했다")
    plants.append(("이름을 바꾼 마지막 단계 머리 줄", None, renamed, None, 1))

    codes = []
    for what, planted_doc, planted_script, planted_preamble, want in plants:
        got = _planted(workflow, script, planted_doc, planted_script, planted_preamble)
        if got != want:
            raise Unmeasurable(
                f"음성 대조 실패 — 판정 경로가 {want} 를 내지 않는다(냈다: {got}): {what}"
            )
        codes.append(got)
    return codes


def _git(repo: Path, *args: str, env: dict[str, str]) -> subprocess.CompletedProcess[str]:
    done = subprocess.run(
        [
            "git",
            "-c",
            "user.email=gate@example.invalid",
            "-c",
            "user.name=gate",
            "-c",
            "init.defaultBranch=main",
            "-C",
            str(repo),
            *args,
        ],
        capture_output=True,
        text=True,
        check=False,
        env=env,
    )
    if done.returncode != 0:
        raise Unmeasurable(f"조건 step 의 거동을 잴 수 없다 — git {args[0]}: {done.stderr.strip()}")
    return done


def condition_behaviour() -> int:
    """**든 글자를 돌려서** 잰다 — 임시 저장소에서 든 입력들로, 돈 경우의 수를 돌려준다 (D-9).

    일회 측정을 evidence 에 적는 것으로는 회귀를 막지 못한다. 「틀리면 main 의 run 이 증인이다」도
    PR 갈래에는 거짓이다(main 의 push 는 늘 통째로 도는 갈래만 지난다). 그래서 게이트가 돌 때마다
    같은 글자를 같은 입력으로 돌린다. 선례: 밖의 감시 술어를 fixture 로 재는 가드.
    """
    seeds = (
        "README.md",
        "tools/one-command-check.sh",
        ".github/workflows/ci.yml",
        "tools/one-command-parity.py",
    )
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        held = root / "cond.sh"
        held.write_text(CONDITION_RUN, encoding="utf-8")
        # git 설정을 **시스템·전역까지** 끊는다 — `HOME` 만 옮기면 `/etc/gitconfig` 의
        # `init.templateDir`·`core.hooksPath` 가 임시 저장소에 따라붙는다(이 호스트에는 그 파일이
        # 없어 지금은 공허한 축이지만, 공허한 격리는 격리가 아니다).
        env = {
            "PATH": os.environ.get("PATH", "/usr/bin:/bin"),
            "HOME": str(root),
            "GIT_CONFIG_SYSTEM": str(root / "없는-시스템-설정"),
            "GIT_CONFIG_GLOBAL": str(root / "없는-전역-설정"),
        }
        repo = root / "repo"
        for rel in seeds:
            seed = repo / rel
            seed.parent.mkdir(parents=True, exist_ok=True)
            seed.write_text("씨앗\n", encoding="utf-8")
        _git(repo, "init", "-q", env=env)
        _git(repo, "add", "-A", env=env)
        _git(repo, "commit", "-qm", "base", env=env)
        base = _git(repo, "rev-parse", "HEAD", env=env).stdout.strip()

        ran = 0
        for event, change, want_rc, want_full in CONDITION_CASES:
            base_sha = base
            if change == "@no-base":
                base_sha = ""
            elif change == "@bad-base":
                base_sha = "0" * 40
            elif change.startswith("@rename:"):
                moved = change.split(":", 1)[1]
                _git(repo, "checkout", "-q", "-B", "probe", base, env=env)
                _git(repo, "mv", moved, f"{moved}.moved", env=env)
                _git(repo, "commit", "-qm", "rename", "--", moved, f"{moved}.moved", env=env)
            elif change.startswith("@merge:"):
                # **실제 PR 체크아웃의 꼴** — 첫 부모가 base 인 병합 커밋이다.
                touched = change.split(":", 1)[1]
                _git(repo, "checkout", "-q", "-B", "pr", base, env=env)
                (repo / touched).write_text("PR 갈래\n", encoding="utf-8")
                _git(repo, "add", "--", touched, env=env)
                _git(repo, "commit", "-qm", "pr", "--", touched, env=env)
                _git(repo, "checkout", "-q", "-B", "probe", base, env=env)
                _git(repo, "merge", "-q", "--no-ff", "-m", "merge", "pr", env=env)
            elif change == "@no-merge-base":
                # base 는 읽히는 커밋이지만 HEAD 와 **공통 조상이 없다**(고아 가지).
                _git(repo, "checkout", "-q", "-B", "probe", base, env=env)
                _git(repo, "checkout", "-q", "--orphan", "orphan", env=env)
                _git(repo, "commit", "-qm", "orphan", "--allow-empty", env=env)
                base_sha = _git(repo, "rev-parse", "HEAD", env=env).stdout.strip()
                _git(repo, "checkout", "-q", "probe", env=env)
            elif change:
                _git(repo, "checkout", "-q", "-B", "probe", base, env=env)
                (repo / change).write_text("바뀜\n", encoding="utf-8")
                _git(repo, "add", "--", change, env=env)
                _git(repo, "commit", "-qm", "edit", "--", change, env=env)
            # **비공허 대조** — PR 갈래는 바뀐 경로가 실제로 있어야 무언가를 잰 것이다.
            if event == "pull_request" and want_rc == 0:
                names = _git(
                    repo, "diff", "--name-only", "--no-renames", f"{base}...HEAD", "--", env=env
                ).stdout.split()
                if not names:
                    raise Unmeasurable(f"조건 step 의 입력이 공허하다 — 바뀐 경로 0: {change}")
            output = root / "github_output"
            output.write_text("", encoding="utf-8")
            done = subprocess.run(
                ["bash", str(held)],
                cwd=repo,
                capture_output=True,
                text=True,
                check=False,
                env={**env, "EVENT_NAME": event, "BASE_SHA": base_sha, "GITHUB_OUTPUT": str(output)},
            )
            wrote = [
                line.split("=", 1)[1]
                for line in output.read_text(encoding="utf-8").split("\n")
                if line.startswith("full=")
            ]
            full = wrote[-1] if wrote else ""
            rc_ok = done.returncode != 0 if want_rc == "!0" else done.returncode == want_rc
            if not rc_ok or full != want_full:
                raise Unmeasurable(
                    f"조건 step 의 거동이 든 것과 다르다 — 입력({event} · {change or '없음'}): "
                    f"exit {done.returncode}(듦 {want_rc}) · full={full or '없음'}(듦 {want_full or '없음'})"
                )
            ran += 1
    return ran


def _end_step_name(preamble: tuple[str, ...]) -> str:
    """끝 단계의 이름은 **든 머리말 안에 한 번** 적힌다(D-1) — 하네스가 그 값을 거기서 읽는다.

    두 벌로 들면 갈린다(하네스만 고친 저자가 지나가거나, 머리말만 고친 저자에게 공허한 입력이 간다).
    """
    marker = 'ONE_COMMAND_END_STEP="'
    found = [line for line in preamble if line.startswith(marker) and line.endswith('"')]
    if len(found) != 1:
        raise Unmeasurable(
            f"든 머리말에 끝 단계의 이름을 든 줄이 {len(found)} 개다 — 끝 증인을 잴 수 없다"
        )
    return found[0][len(marker) : -1]


def end_witness_behaviour(preamble: tuple[str, ...]) -> int:
    """**든 머리말을 돌려서** 끝 증인의 거동을 잰다 — 돈 경우의 수를 돌려준다(D-3).

    일회 측정은 회귀를 막지 못한다(그 측정은 세션과 함께 죽는다). 그래서 게이트가 돌 때마다 든 글자
    뒤에 지어낸 본문과 끝 단계 줄을 붙여 돌린다. 머리말을 **인자로** 받는 까닭은 하네스 자신의 자기
    대조(D-4)다 — 판정 줄을 무력화한 머리말을 주면 이 함수가 멈춰 서야 한다.
    """
    end_step = _end_step_name(preamble)
    head = "\n".join(preamble)
    # 환경을 비운다 — **실행 경로와 로캘만**(D-3). 임시 파일의 자리(`TMPDIR`)는 주지 않는다: 머리말의
    # 기본 자리로 가는 가지가 CI 와 같은 꼴이고, 그 파일은 바깥이 지운다.
    env = {"PATH": os.environ.get("PATH", "/usr/bin:/bin"), "LC_ALL": "C"}
    ran = 0
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        script = root / "one-command-check.sh"
        step_file = root / "직접-띄운-안-실행의-단계-파일"
        for name, body, want_rc in END_WITNESS_CASES:
            tail = "" if body == "@no-end" else f'_step "{end_step}"\n'
            made = "" if body.startswith("@") else body + "\n"
            script.write_text(f"{head}\n{made}{tail}", encoding="utf-8")
            run_env = dict(env)
            if body == "@wrong-parent":
                # 바깥을 건너뛰고 **안 실행을 직접** 띄운다(경계 ②의 호출 꼴) — 다만 「바깥의 PID」
                # 자리에 부모가 아닌 값을 준다. 실행 비트에 매이지 않게 해석기를 앞에 세운다.
                step_file.write_text("", encoding="utf-8")
                run_env["ONE_COMMAND_STEP_FILE"] = str(step_file)
                run_env["ONE_COMMAND_OUTER_PID"] = NOT_A_PARENT_PID
            try:
                done = subprocess.run(
                    ["bash", str(script)],
                    cwd=tmp,
                    capture_output=True,
                    text=True,
                    check=False,
                    env=run_env,
                    timeout=END_WITNESS_TIMEOUT_SECONDS,
                )
            except (OSError, subprocess.SubprocessError) as exc:
                raise Unmeasurable(f"끝 증인의 거동을 잴 수 없다 — 입력({name}): {exc}") from exc
            rc_ok = done.returncode != 0 if want_rc == "!0" else done.returncode == want_rc
            if not rc_ok:
                raise Unmeasurable(
                    f"끝 증인의 거동이 든 것과 다르다 — 입력({name}): "
                    f"exit {done.returncode}(듦 {want_rc})"
                )
            if body == "@wrong-parent" and step_file.read_text(encoding="utf-8"):
                raise Unmeasurable(
                    f"끝 증인 — 입력({name})이 첫 단계 머리를 지나 그 파일에 이름을 썼다"
                    "(부모 검사가 서지 않는다)"
                )
            ran += 1
    return ran


def main() -> int:
    if len(sys.argv) != 3:
        sys.stderr.write(f"사용법: {sys.argv[0]} <ci.yml> <one-command-check.sh>\n")
        return 2
    workflow, script = Path(sys.argv[1]), Path(sys.argv[2])
    for path in (workflow, script):
        if not path.is_file():
            sys.stderr.write(f"파일이 없다: {path}\n")
            return 2

    try:
        # **본 판정을 먼저** 돌려 판정 불가(2)를 가른다 — 앞 판은 음성 대조가 먼저 돌아, 깨진 입력이
        # 2 가 아니라 traceback 과 1 로 끝났다.
        rc, violations, counted = compare(workflow, script)
    except Unmeasurable as exc:
        sys.stderr.write(f"{exc} — 두 쪽을 견줄 수 없다(판정 불가)\n")
        return 2
    except Exception:  # noqa: BLE001 — **종료 코드 1 은 어긋남 판정 한 자리에서만** 난다(D-16)
        traceback.print_exc()
        sys.stderr.write("게이트가 끝까지 재지 못했다 — 재지 못한 것은 통과가 아니다(판정 불가)\n")
        return 2

    # **본 판정의 1 이 먼저다**(D-23) — 어긋남을 냈으면 그 자리에서 끝낸다. 그 뒤의 자기 대조가 같은
    # 어긋남 때문에 심기에 실패하면 2 로 바뀌어 원인을 가린다(실측: 대문자 id 변이가 1 에서 2 가 됐다).
    if rc != 0:
        sys.stderr.write(
            "one-command 등식 위반 — 그 스크립트가 도는 명령이 세 job 의 명령과 다르다:\n"
        )
        sys.stderr.write("\n".join(violations) + "\n")
        return 1

    try:
        codes = negative_control(workflow, script)
        cases = condition_behaviour()
        witness = end_witness_behaviour(SCRIPT_PREAMBLE)
        # 통과 문면의 수는 **실제로 돈 것**에서 온다(D-12) — 글자 상수였을 때는 대조를 꺼도 같은 문면이
        # 찍혔다. 든 수와 다르면 통과가 아니다. 이 비교도 **이 묶음 안**이다: 하네스 호출을 지우면
        # 이름이 없어 터지는데, 그것도 「재지 못한 것」이라 2 여야 한다(앞 판은 traceback 과 1 이었다).
        if (len(codes), cases, len(CONDITION_CASES), witness, len(END_WITNESS_CASES)) != (
            NEGATIVE_CONTROLS,
            CONDITION_CASE_COUNT,
            CONDITION_CASE_COUNT,
            END_WITNESS_CASE_COUNT,
            END_WITNESS_CASE_COUNT,
        ):
            sys.stderr.write(
                f"자기 대조가 든 수만큼 돌지 않았다 — 음성 대조 {len(codes)}(듦 {NEGATIVE_CONTROLS}) · "
                f"조건 step 입력 {cases}·표 {len(CONDITION_CASES)}(듦 {CONDITION_CASE_COUNT}) · "
                f"끝 증인 입력 {witness}·표 {len(END_WITNESS_CASES)}(듦 {END_WITNESS_CASE_COUNT}) · "
                "판정 불가\n"
            )
            return 2
    except Unmeasurable as exc:
        sys.stderr.write(f"{exc} — 두 쪽을 견줄 수 없다(판정 불가)\n")
        return 2
    except Exception:  # noqa: BLE001 — 위와 같은 받이(D-16)
        traceback.print_exc()
        sys.stderr.write("게이트가 끝까지 재지 못했다 — 재지 못한 것은 통과가 아니다(판정 불가)\n")
        return 2

    # 「전부 붉음」은 1 과 2 를 한 말로 접는다 — 이 저장소의 어휘는 둘을 늘 가른다. 센 것은 **돌려받은
    # 코드**다(기대한 코드가 섞여 있다는 사실을 가리지 않는다).
    print(
        f"one-command 등식 통과 — (작업 디렉터리, 명령 줄) {counted} 줄이 세 job 과 세 절에서 같은 열 · "
        f"CI 전용 id {sum(len(v) for v in CI_ONLY_IDS.values())} · 조건식을 든 step {CONDITION_IF_USES} · "
        f"음성 대조 {len(codes)} 전부 기대대로(어긋남 {codes.count(1)} · 판정 불가 {codes.count(2)}) · "
        f"조건 step 의 든 글자를 {cases} 입력으로 돌려 전부 기대대로 · "
        f"끝 증인의 든 머리말을 {witness} 입력으로 돌려 전부 기대대로"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

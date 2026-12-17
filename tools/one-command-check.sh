#!/usr/bin/env bash
# 완료 조건 1(milestone-6.md 「새 checkout/clean database 에서 one-command
# build/test 가능」). Kotlin 전건 + Python 전건 + web 전건을 **한 명령**으로 순차 실행한다.
#
# 내부 명령은 `.github/workflows/ci.yml` 의 세 job(`check`·`ml-engine`·`web`)이 돌리는 명령
# **그대로**다(하네스 2026-09-12 「부분 게이트를 전건 대신 돌리지 않는다 — 정본은 CI
# 워크플로 job 이 돌리는 명령 그대로이고, 줄일 수 있는 단위는 게이트가 아니라 job」) —
# 새 축약·새 플래그를 만들지 않는다. CI 전용 step(체크아웃·툴체인 설치·**브라우저 시스템
# 패키지 설치(apt)**·아티팩트 업로드)만 뺀다 — 그 나머지 게이트 명령은 순서까지 ci.yml 과 같다
# (PR #75 리뷰 F — apt step 이 열거에서 빠져 있었다).
#
# **chore 2026-12-16 — 그 등식은 이제 게이트가 든다**(`tools/one-command-parity.py`, 아래 Python
# 절에서 돈다). 게이트가 보는 CI 전용의 표지는 step `id` 의 접두 `ci-only-` 이고, 위 괄호는 그 부류를
# 사람 말로 적은 것이지 **전수가 아니다** — 표지가 붙은 자리에는 S-20 의 조건 계산과 그 조건을 보는
# web 설치(`npm ci`)도 든다. 판정은 열거가 아니라 그 표지와 (작업 디렉터리, 명령 줄) 열의 등식이다.
# 같은 라운드에서 `check` job 의 S-20 은 **조건부**가 됐다: main 의 push 와 이 스크립트·그 워크플로·
# 그 게이트를 만진 PR 에서만 이 스크립트가 통째로 돈다.
#
# **chore 2026-12-17 — 이 스크립트는 「끝까지 갔다」는 증인을 스스로 든다.** 머리말이 자기 자신을 한 번
# 더 띄운다(바깥 → 안). 바깥은 임시 파일 하나를 만들어 그 경로와 **자기 PID** 를 환경으로 넘기고 안이
# 끝나기를 앞쪽에서 기다린다. 안의 단계 머리 함수는 불릴 때마다 그 단계의 이름을 그 파일에 덮어쓴다.
# 안이 0 이 아닌 코드로 끝나면 바깥은 그 코드를 **그대로** 내고, 0 인데 그 파일의 마지막 이름이 끝
# 단계가 아니면 사유를 적고 1 로 끝난다 — **0 은 이제 「끝 단계까지 돌았다」를 뜻한다**.
# 까닭: step 끝의 흐름·상태 줄(종료 따위)을 워크플로와 이 스크립트 두 쪽에 **같게** 두면 job 은 step
# 마다 새 셸이라 전부 돌지만 이 스크립트는 한 셸이라 거기서 **조용히 0 으로 끝났다**(PR #269 verifier
# 실측 — 외부 호출 37 → 13 인데 초록이었고, 등식 게이트는 열이 같아 보지 못한다). 금지할 줄을 세지
# 않는다 — 재는 것은 「마지막으로 돈 단계 머리가 끝 단계인가」 하나이고, 재는 자리가 그 셸의 **밖**이다.
# 단계 머리 함수가 쓰기 **앞에** 「지금의 부모가 그 PID 인가」를 보는 까닭은 바깥만 밖에서 죽은 경우다 —
# 그때 판정할 바깥이 없으므로 안도 다음 단계 머리에서 멈춘다(한 프로세스이던 때와 같은 거동: 돌던 명령
# 하나는 마치고 뒤 단계는 돌지 않는다). 그 거동은 `tools/one-command-parity.py` 가 **든 머리말을 매 실행
# 돌려서** 잰다 — 머리말을 고치려면 두 자리를 고쳐야 한다.
#
# 각 단계 실패를 삼키지 않는다(우회 (5)) — `set -euo pipefail` + 파이프 미사용(각 명령을
# 독립 스텝으로 실행, `PIPESTATUS` 확인이 필요한 파이프가 없다).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ONE_COMMAND_SELF="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/$(basename "${BASH_SOURCE[0]}")"
cd "$REPO_ROOT"

ONE_COMMAND_END_STEP="완료 — Kotlin 전건 + Python 전건 + web 전건 통과"
if [ -z "${ONE_COMMAND_STEP_FILE:-}" ]; then
  ONE_COMMAND_STEP_FILE="$(mktemp "${TMPDIR:-/tmp}/one-command-step.XXXXXX")"
  export ONE_COMMAND_STEP_FILE
  export ONE_COMMAND_OUTER_PID="$$"
  _inner_rc=0
  bash "$ONE_COMMAND_SELF" || _inner_rc=$?
  _last_step="$(cat "$ONE_COMMAND_STEP_FILE" 2>/dev/null || true)"
  rm -f "$ONE_COMMAND_STEP_FILE"
  [ "$_inner_rc" = 0 ] || exit "$_inner_rc"
  if [ "$_last_step" != "$ONE_COMMAND_END_STEP" ]; then
    echo "전건이 끝 단계에 닿지 못한 채 0 으로 끝났다 — 마지막으로 돈 단계: ${_last_step:-<없음>}" >&2
    exit 1
  fi
  exit 0
fi

_step() {
  if [ -n "${ONE_COMMAND_OUTER_PID:-}" ]; then
    _now_parent="$(awk '$1 == "PPid:" { print $2 }' "/proc/$$/status" 2>/dev/null || true)"
    if [ "$_now_parent" != "$ONE_COMMAND_OUTER_PID" ]; then
      echo "바깥 실행(PID ${ONE_COMMAND_OUTER_PID})이 더 이상 내 부모가 아니다 — 지금의 부모: ${_now_parent:-<읽지 못함>}. 끝 증인이 설 수 없어 여기서 멈춘다" >&2
      exit 1
    fi
  fi
  printf '%s\n' "$1" > "$ONE_COMMAND_STEP_FILE"
  echo ""
  echo "== one-command-check: $1 =="
}

# ---- Kotlin(check job) ----
_step "Kotlin — ./gradlew --no-daemon check"
./gradlew --no-daemon check

# F-6(D-6C-9, MEDIUM) — ci.yml 의 `check` job 은 이 step 도 돈다(OPEN-ADR-06
# 측정 입력). 머리 주석의 "CI 전용 step 만 뺀다"는 체크아웃·툴체인 설치·아티팩트 업로드
# 셋을 가리키고 이 step 은 그 셋이 아니다 — 뺐던 것이 축어 불일치였다.
_step "Kotlin — ./gradlew --no-daemon qualityBaseline"
./gradlew --no-daemon qualityBaseline

# cr-shell H-1 — ci.yml `check` job 의 「다언어 중복 증가 방지」 step. CI 전용 네 부류
# (체크아웃·툴체인 설치·브라우저 apt·아티팩트 업로드)가 아니므로 빼지 않는다 — 빼면 로컬
# acceptance 가 이 게이트를 **영원히 돌리지 않고**, 중복 증가는 PR 의 CI 에서 처음 붉는다
# (F-6 과 같은 결함). ci.yml 에서는 이 자리에 setup-python·setup-uv 가 끼지만 그 둘이 CI 전용이다.
#
# 앞 `./gradlew --no-daemon check` 가 남긴 `*/build/reports/cpd/*-observed.xml` 을 입력으로
# 읽으므로 **그 step 뒤여야 한다**. 단독 실행은 `reports=[]` 로 exit 2 다(fail-closed).
_step "다언어 중복 증가 방지 — python3 tools/duplication-ratchet.py"
python3 tools/duplication-ratchet.py

# ---- Python(ml-engine job, working-directory: ml-engine) ----
cd "$REPO_ROOT/ml-engine"

_step "Python — install (S-1)"
uv sync --frozen --all-extras

_step "Python — serving extras 분리 확인 (S-1b)"
# 아래 `set -euo pipefail` 은 이미 서 있다(파일 머리) — job 쪽 블록의 **첫 줄과 글자를 맞춘다**.
# 등식 게이트는 (작업 디렉터리, 명령 줄)을 견주므로, 「뜻은 같고 글자가 다른」 자리를 두지 않는다.
set -euo pipefail
uv sync --frozen --extra serving --no-dev
for m in sqlalchemy psycopg requests httpx celery; do
  if uv run --no-sync python -c "import $m" >/dev/null 2>&1; then
    echo "금지 패키지 $m 이 serving extras 에 설치됐다" >&2
    exit 1
  fi
done
uv sync --frozen --all-extras

_step "Python — ruff (S-2)"
uv run ruff check .
uv run ruff format --check .

_step "Python — mypy --strict (S-3)"
uv run mypy --strict src/ml_engine

_step "Python — import-linter (S-4)"
uv run lint-imports

_step "Python — pytest (S-5)"
uv run python -m pytest tests -q

_step "Python — 설계 래칫 (S-6)"
uv run python tools/design_ratchet.py --check

_step "Python — 재활용 출처 두 자리 대조 (S-7)"
# S-1b 와 같은 사유로 job 쪽 블록의 첫 줄과 글자를 맞춘다(이미 서 있다).
set -euo pipefail
uv run python tools/reuse_provenance_check.py
if uv run python tools/reuse_provenance_check.py --evidence tests/gates/fixtures/reuse-mismatch.md; then
  echo "양성 대조(어긋난 evidence)가 실패해야 하는데 통과했다" >&2
  exit 1
fi

_step "Python — 버전 두 자리 대조 (S-9)"
uv run python -c "import tomllib,pathlib; p=tomllib.load(open('pyproject.toml','rb')); v=pathlib.Path('.python-version').read_text().strip(); assert v.startswith('3.12') and '3.12' in p['project']['requires-python'], (v, p['project']['requires-python'])"

_step "Python — wheel 빌드 + 설치본 재수출 확인 (S-11)"
# reviewer LOW — 산출물이 스크립트 종료 후 `/tmp` 에 남아 로컬 반복 실행마다 쌓였다.
# 종료 시(성공·실패 무관) 지운다. chore 2026-12-16 — **CI `ml-engine` job 의 S-11 도 같은 세 줄**
# 이다(앞 판은 거기서 `-o /tmp/ml-engine-wheel` 한 줄이었다). 이름을 두 자리가 함께 쓰므로
# `one-command` 를 떼었다.
WHEEL_DIR="$(mktemp -d /tmp/ml-engine-wheel.XXXXXX)"
trap 'rm -rf "$WHEEL_DIR"' EXIT
uv build --wheel -o "$WHEEL_DIR"
uv run python -m pytest tests/gates/test_wheel_reexport.py -q

_step "Python — 워크플로 액션 핀 수집 등식 (S-12)"
uv run --no-sync python ../tools/workflow-action-pins-parity.py ../.github/workflows

# chore 2026-12-16(D-4) — ci.yml `ml-engine` job 의 「one-command 전건 등식」 step 과 **같은 명령
# 줄**이다. 이 게이트가 견주는 열에는 **자기 이 줄도 들어 있다** — 한쪽에만 더하면 그 자리에서
# 붉는다. 단계 번호를 붙이지 않는 사유는 그 job 의 주석이 적는다(M6 의 `S-n` 등록부).
_step "Python — one-command 전건 등식 (스크립트 세 절 ↔ 세 job)"
uv run --no-sync python ../tools/one-command-parity.py ../.github/workflows/ci.yml ../tools/one-command-check.sh

# ---- web(web job, working-directory: web) ----
# M7/7A — ci.yml `web` job 의 명령을 순서까지 그대로 둔다. 뺀 CI 전용 step 은 둘이다:
# 체크아웃·setup-node(툴체인 설치)와 `npx playwright install-deps chromium`(브라우저가 쓰는
# 시스템 패키지 설치 — apt 를 건드리므로 로컬에서 돌릴 것이 아니다). 브라우저 자체 설치
# (W-10)는 **여기 있다** — 새 checkout 에서 이 스크립트 하나로 e2e 까지 돌 수 있어야 완료
# 조건 1 이고, 그래서 job 쪽도 그 두 명령을 나눠 두었다(축약·새 플래그를 만들지 않는다).
# **그 「e2e 까지」는 브라우저의 시스템 패키지가 이미 있는 장비를 전제한다**(PR #75 리뷰 V) —
# 없는 장비에서는 이 스크립트가 아니라 `npx playwright install-deps chromium`(apt·sudo)이
# 먼저 필요하다. 그 전제는 evidence 의 알려진 제한에 등재돼 있다.
#
# CI 에서 이 스크립트를 돌리는 `check` job 에는 그 두 CI 전용 step(setup-node · install-deps)이
# **그 job 안에** 있다(code-review r1 F-3) — 여기서 빼는 것은 「로컬에서 하지 않는다」는 뜻이고
# 「CI 에서 없다」는 뜻이 아니다. chore 2026-12-16 — 그 둘은 S-20 과 **같은 조건**을 보므로 이
# 스크립트가 돌지 않는 run 에서는 함께 돌지 않는다(그 전제만 깔고 쓰지 않는 일이 없다).
cd "$REPO_ROOT/web"

_step "web — install (W-1)"
npm ci

_step "web — eslint (W-2)"
npm run lint

_step "web — typecheck (W-3)"
npm run typecheck

_step "web — 컴파일 경계 전제 (W-4)"
npm run gate:src-tree

_step "web — OpenAPI 생성 타입 바이트 등식 (W-5)"
npm run api:types:check

_step "web — vitest (W-6)"
npm run test

_step "web — 게이트 test 실행 확인 (W-7)"
npm run gate:tests

_step "web — build (W-8)"
npm run build

_step "web — 번들 경계 카나리 (W-9)"
npm run gate:boundary-canary

_step "web — Playwright chromium 설치 (W-10)"
npx playwright install chromium

_step "web — Playwright 스모크 (W-11)"
npm run test:e2e

# M7/7E-1 — 여정 e2e 의 입력. ci.yml `web` job 의 W-12 와 **같은 명령**이고, 거기서 CI 전용인
# 것은 setup-java·setup-gradle(툴체인 설치)뿐이다. 로컬에서는 위 Kotlin 절이 이미 컴파일했으므로
# 이 명령은 보통 UP-TO-DATE 다. chore 2026-12-16 — **서브셸이 아니라 `cd` 로 옮긴다**: job 쪽은 그
# step 의 `working-directory` 로 뿌리를 가리키고, 등식 게이트는 (작업 디렉터리, 명령 줄)을
# 견주므로 서브셸 꼴은 **판정 불가**다.
cd "$REPO_ROOT"
_step "web — 앱 배포물 빌드 (W-12)"
./gradlew --no-daemon :app:bootJar
cd "$REPO_ROOT/web"

# 여정 e2e — **docker 가 필요하다**(버릴 Postgres). 브라우저 시스템 패키지와 같은 부류의
# 장비 전제이고 evidence 의 알려진 제한에 등재한다.
_step "web — 여정 e2e (W-13)"
npm run test:e2e:journey

_step "완료 — Kotlin 전건 + Python 전건 + web 전건 통과"

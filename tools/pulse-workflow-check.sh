#!/usr/bin/env bash
# M17/17M — 예약 감시 워크플로(`.github/workflows/pulse.yml`)의 **끌 수 있는 자리들을 잠근다**.
#
#     ./tools/pulse-workflow-check.sh [워크플로 경로]
#
# 인자는 **변이 음성 대조가 쓴다** — 대조는 사본을 만들어 그 사본을 가리켜 이 스크립트를 다시
# 돌린다. 작업 트리의 워크플로를 제자리에서 고쳐 쓰지 않는다: 그 꼴은 중간에 끊기면 변이본이
# 트리에 남고, 다음 커밋이 그것을 들고 간다.
#
# 이 감시의 값은 **돌고 있다는 것**에 있다. 그런데 감시를 끄는 가장 싼 길은 고장이 아니라 한 줄이고,
# 그 한 줄들은 **고장과 달리 조용하다** — 꺼진 감시는 초록으로 보인다.
#
# **텍스트 grep 으로 세지 않는다**(verifier r1 H2). 앞 판은 어휘 계수였고 변이 **일곱이 전부
# 초록**이었다: 흐름 매핑 `- {if: false, …}`(앞 글자가 `{`) · 들여쓴 job 수준 `permissions` ·
# `runs-on: no-such-label`(영원히 대기하고 실패하지 않는다) · `${{ vars.X || '…' }}` · 오지 않는
# 날의 cron · `echo ./tools/pulse-check.sh`(호출 문자열은 있고 실행은 없다) · 최상위 키 중복.
# 그래서 판정을 **YAML 파서를 통과한 구조**에 건다(`tools/pulse-workflow-contract.py`) — 우회하려면
# YAML 의 뜻을 바꿔야 하고, 그러면 GitHub 이 읽는 것도 같이 바뀐다.
#
# 이 셸이 지는 것은 둘뿐이다: **파일을 넘는 등식**(인증서 임계 ↔ runbook)과 **변이 음성 대조**.
# `steps.<id>` 참조 축은 `tools/workflow-step-refs-check.sh` 가 디렉터리 전체에서 본다.
set -euo pipefail

_die() { echo "pulse-workflow-check: $1" >&2; exit "${2:-1}"; }

SELF="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
TOOLS="$(cd "$(dirname "$0")" && pwd)"
cd "$(dirname "$0")/.."
WF="${1:-.github/workflows/pulse.yml}"
[ -f "$WF" ] || _die "워크플로가 없다: $WF" 2
command -v python3 >/dev/null 2>&1 || _die "python3 가 필요하다" 2

FAILS=0
_fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

echo "== 구조 판정 — 파서를 통과한 문서에 대고 묻는다"
# **판정 불가(2)를 통과로 읽지 않는다.** 파서가 없거나 문서가 파싱되지 않으면 이 게이트는 아무것도
# 재지 못한 것이고, 그 상태는 초록이 아니다 — 그대로 밖으로 낸다(CI 가 붉는다).
set +e
"$TOOLS/pulse-workflow-contract.py" "$WF" \
  --require ./tools/pulse-check.sh \
  --require ./tools/prod-cert-check.sh
contract_rc=$?
set -e
case "$contract_rc" in
  0) : ;;
  1) _fail "구조 판정에서 위반이 나왔다(위 FAIL 줄)" ;;
  *) _die "구조 판정이 서지 않았다(종료 ${contract_rc}) — 재지 못한 것은 통과가 아니다" "$contract_rc" ;;
esac

echo "== 인증서 임계가 운영의 값과 **같다**"
# Codex r1 ③ — 워크플로가 임계를 주지 않아 `prod-cert-check.sh` 의 기본값 21 이 섰고, 운영은
# 구매 인증서라 runbook §4.7-4 가 30 을 쓴다. **9 일이 밖에서 보이지 않는** 상태였다. 두 자리의
# 수를 **집합 등식**으로 묶는다 — 어느 쪽을 고쳐도 다른 쪽을 고치지 않으면 붉는다.
#
# 이 축은 **파일을 넘는다**(워크플로 ↔ runbook)므로 구조 판정 밖에 둔다. 범위를 `--min-days <수>`
# 라는 **실행 꼴**로 한정한다(산문의 「30일」까지 세면 보존 기간 같은 무관한 수가 섞인다). 양쪽이
# **각각 한 값**이어야 한다 — 두 값이면 어느 것이 운영의 값인지 이 게이트가 말할 수 없고, 그
# 상태를 통과시키면 등식이 「아무 값이나 하나는 같다」로 약해진다.
RUNBOOK="docs/runbook/m7-7f-production.md"
_min_days() { command grep -oE '[-][-]min-days[[:space:]]+[0-9]+' | command grep -oE '[0-9]+' | sort -u; }
if [ ! -f "$RUNBOOK" ]; then
  _fail "runbook 이 없다: $RUNBOOK — 임계 등식을 잴 수 없다"
else
  wf_days="$(command grep -vE '^[[:space:]]*#' "$WF" | _min_days)"
  rb_days="$(_min_days < "$RUNBOOK")"
  wf_n="$(printf '%s\n' "$wf_days" | command grep -c . || true)"
  rb_n="$(printf '%s\n' "$rb_days" | command grep -c . || true)"
  if [ "$wf_n" = "1" ] && [ "$rb_n" = "1" ] && [ "$wf_days" = "$rb_days" ]; then
    echo "  ok  임계 ${wf_days} 일 — 워크플로 == runbook"
  else
    _fail "인증서 임계가 어긋났다 — 워크플로[${wf_days}] (값 ${wf_n} 개) · runbook[${rb_days}] (값 ${rb_n} 개). 밖의 감시가 운영보다 느슨하면 그 차이만큼 경보 창이 밖에서 보이지 않는다"
  fi
fi

echo "== 변이 음성 대조 — 각 단언이 실제로 무언가를 진다"
# **바꿔치운다**(더하지 않는다). 변이본에서 그 단언이 **붉어져야** 한다. 붉어지지 않으면 위의
# 초록은 「막았다」가 아니라 「재지 않았다」와 같은 값이다. 아래 열하나 중 **일곱은 verifier r1
# 이 초록으로 통과시킨 것**이고(H2), 그 일곱이 이 판에서 붉는지가 이 수정의 유일한 증거다.
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
_mutate_and_expect_red() {
  local name="$1" sed_expr="$2" mutant="$WORK/pulse.yml" rc
  sed "$sed_expr" "$WF" > "$mutant"
  cmp -s "$WF" "$mutant" && { _fail "변이 '${name}' 가 아무것도 바꾸지 않았다 — 앵커가 어긋났다"; return; }
  # **사본을 가리켜** 이 스크립트를 다시 돌린다(같은 술어를 쓴다 — 술어를 두 벌 쓰면 둘이 갈린다).
  set +e
  PULSE_WORKFLOW_CHECK_NO_MUTATION=1 "$SELF" "$mutant" >/dev/null 2>&1
  rc=$?
  set -e
  if [ "$rc" != "0" ]; then
    echo "  ok  ${name} → 변이본에서 붉다(${rc})"
  else
    _fail "${name} — 변이본이 초록이다: 그 단언은 아무것도 지지 않는다"
  fi
}

if [ "${PULSE_WORKFLOW_CHECK_NO_MUTATION:-0}" != "1" ]; then
  _mutate_and_expect_red "if: 를 심는다" \
    's|^    steps:$|    steps:\n      - if: false\n        run: "true"|'
  # **흐름 매핑**이다(verifier H2 ④). 앞 판의 문자 클래스는 `if` 앞 글자가 `{` 라 비켜 갔다 —
  # 파서는 같은 매핑으로 읽으므로 표기 차이가 사라진다.
  _mutate_and_expect_red "흐름 매핑으로 if 를 심는다" \
    's|^    steps:$|    steps:\n      - {if: false, run: "true"}|'
  _mutate_and_expect_red "continue-on-error 를 심는다" \
    's|^    runs-on: ubuntu-latest$|    runs-on: ubuntu-latest\n    continue-on-error: true|'
  _mutate_and_expect_red "술어 호출을 지운다" \
    's|^          ./tools/pulse-check.sh.*$|          true|'
  # **호출 문자열만 남긴다**(verifier H2 ②). 이름은 본문에 있고 실행은 없다 — 「존재」를 보던
  # 앞 판은 이것을 통과시켰다.
  _mutate_and_expect_red "호출을 echo 로 바꾼다" \
    's@^          ./tools/pulse-check.sh@          echo ./tools/pulse-check.sh@'
  _mutate_and_expect_red "실패를 삼킨다(|| true)" \
    's@^          ./tools/pulse-check.sh.*$@&  || true@'
  _mutate_and_expect_red "잡은 코드를 버린다(exit 0)" \
    's|^          exit "$rc_cert"$|          exit 0|'
  _mutate_and_expect_red "cron 을 지운다" '/^    - cron:/d'
  # **오지 않는 날**과 **연 1 회**(verifier H2 ⑦). 「cron 줄이 있다」로는 둘 다 초록이었다.
  _mutate_and_expect_red "오지 않는 날의 cron" "s|'7 \*/6 \* \* \*'|'0 0 30 2 *'|"
  _mutate_and_expect_red "주기를 하루로 늘린다" "s|'7 \*/6 \* \* \*'|'7 7 * * *'|"
  _mutate_and_expect_red "permissions 를 넓힌다(최상위)" \
    's|^  contents: read$|  contents: read\n  issues: write|'
  # **job 수준**은 최상위를 덮는다(verifier H2 ③ · code review #2). 들여쓴 블록이라 열 0 의
  # 술어 밖이었다.
  _mutate_and_expect_red "job 수준 permissions 를 넓힌다" \
    's|^  pulse:$|  pulse:\n    permissions: write-all|'
  # **없는 라벨**의 job 은 큐에서 기다리다 사라진다 — 실패가 아니다(verifier H2 ⑤).
  _mutate_and_expect_red "없는 러너 라벨" \
    's|^    runs-on: ubuntu-latest$|    runs-on: no-such-runner-label|'
  # **폴백**은 「변수 부재 → exit 3」을 영원히 오지 않게 만든다(verifier H2 ⑥).
  _mutate_and_expect_red "변수에 기본값을 준다" \
    "s@vars.BIDVECTOR_PUBLIC_ORIGIN }}@vars.BIDVECTOR_PUBLIC_ORIGIN || 'https://example.com' }}@"
  _mutate_and_expect_red "변수를 run 본문에 보간한다" \
    's@--origin "$BIDVECTOR_PUBLIC_ORIGIN"@--origin "${{ vars.BIDVECTOR_PUBLIC_ORIGIN }}"@'
  # **최상위 키 중복**(verifier L3). 파서가 조용히 마지막 값을 택하면 사람이 읽는 값과 갈린다 —
  # 그 상태는 판정 불가(2)이고 2 는 초록이 아니다.
  _mutate_and_expect_red "최상위 키를 중복시킨다" \
    's|^permissions:$|permissions:\n  contents: read\npermissions:|'
  # Codex r1 ③ — 임계를 운영(runbook §4.7-4)과 어긋나게 하면 붉어야 한다.
  _mutate_and_expect_red "인증서 임계를 운영과 어긋나게 한다" \
    's|--min-days 30|--min-days 21|'
fi

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-workflow-check: FAIL ${FAILS}" >&2
  exit 1
fi
echo "pulse-workflow-check: OK"

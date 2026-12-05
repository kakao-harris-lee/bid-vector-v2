#!/usr/bin/env bash
# M17/17M — 예약 감시 워크플로(`.github/workflows/pulse.yml`)의 **끌 수 있는 자리들을 잠근다**.
#
#     ./tools/pulse-workflow-check.sh [워크플로 경로]
#
# 인자는 **변이 음성 대조가 쓴다** — 대조는 사본을 만들어 그 사본을 가리켜 이 스크립트를 다시
# 돌린다. 작업 트리의 워크플로를 제자리에서 고쳐 쓰지 않는다: 그 꼴은 중간에 끊기면 변이본이
# 트리에 남고, 다음 커밋이 그것을 들고 간다.
#
# 이 감시의 값은 **돌고 있다는 것**에 있다. 그런데 감시를 끄는 가장 싼 길은 고장이 아니라 한 줄이다:
#   · `if:` 한 줄 → step 이 영원히 skip 된다. **skip 은 실패가 아니라서 job 은 초록이다.**
#   · `continue-on-error: true` → 술어가 붉어도 job 이 초록이다.
#   · `cron` 삭제 → 예약 실행이 사라지고 `workflow_dispatch` 만 남는다(아무도 돌리지 않는다).
#   · 술어 스크립트 호출이 사라짐 → 남는 것은 checkout 하나이고 **매 주기 초록**이다.
#   · `permissions` 확대 → 감시가 쓰기 토큰을 든다(감시의 반경이 감시의 값보다 커진다).
# 넷 모두 **고장과 달리 조용하다** — 그래서 CI 가 구조로 센다.
#
# **문자열 grep 이 아니라 꼴 등식으로 센다**: 「`if:` 가 없다」를 grep 부재로 적으면 들여쓰기나
# 표기 하나로 열린다. 여기서는 (ⓐ) 조건 어휘의 **출현 수 0** (ⓑ) 호출 줄의 **존재** (ⓒ)
# `permissions` 블록의 **키 집합 등식** (ⓓ) `cron` 줄의 존재를 함께 요구하고, 끝에 **변이 음성
# 대조**를 둬 각 단언이 실제로 무언가를 지는지 보인다.
#
# `steps.<id>` 참조 축은 `tools/workflow-step-refs-check.sh` 가 디렉터리 전체에서 본다.
set -euo pipefail

_die() { echo "pulse-workflow-check: $1" >&2; exit "${2:-1}"; }

SELF="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
cd "$(dirname "$0")/.."
WF="${1:-.github/workflows/pulse.yml}"
[ -f "$WF" ] || _die "워크플로가 없다: $WF" 2
command -v python3 >/dev/null 2>&1 || _die "python3 가 필요하다" 2

FAILS=0
_fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

# 주석을 뺀 본문만 센다 — 위 머리글이 설명하는 어휘(`if:` 등)가 계수에 들면 단언이 거짓이 된다.
_body() { command grep -vE '^[[:space:]]*#' "$1"; }

echo "== ⓐ 조건·무시 어휘의 출현 수 0 (주석 밖)"
# 키를 **따옴표로 싸는 꼴도 센다** — YAML 은 `if:` 와 `"if":` 를 같게 읽으므로, 맨 `if:` 만 찾는
# 술어는 따옴표 하나로 열린다(이 게이트 자신의 우회다). 이름 자리를 `['"]?` 로 감싼다.
for token in 'if' 'continue-on-error'; do
  n="$(_body "$WF" | command grep -cE "(^|[[:space:]-])['\"]?${token}['\"]?[[:space:]]*:" || true)"
  if [ "$n" = "0" ]; then
    echo "  ok  ${token}: → 0"
  else
    _fail "${token}: 가 ${n} 번 있다 — 이 워크플로는 조건 없이 돈다(조건은 조용한 off 스위치다)"
  fi
done

echo "== ⓑ 술어 스크립트 호출이 있다"
for script in './tools/pulse-check.sh' './tools/prod-cert-check.sh'; do
  if _body "$WF" | command grep -qF "$script"; then
    echo "  ok  ${script} 호출 있음"
  else
    _fail "${script} 호출이 없다 — 술어 없는 감시는 매 주기 초록이다"
  fi
done

echo "== ⓒ cron 과 permissions"
cron="$(_body "$WF" | command grep -cE "^[[:space:]]*- cron:" || true)"
[ "$cron" -ge 1 ] && echo "  ok  cron 줄 ${cron}" \
  || _fail "cron 줄이 없다 — 예약 실행 없는 감시는 아무도 돌리지 않는다"

# **키 집합 등식**이다(부분집합이 아니다): 권한이 늘면 붉는다.
# **블록을 전부 본다**(Codex r1 ⑤). 앞 판은 열 0 의 `^permissions:` 하나만 읽어서, `jobs.<id>`
# 아래에 들여쓴 **job 수준 `permissions`** 가 보이지 않았다 — job 수준은 최상위를 **덮으므로**
# 그 한 블록이 쓰기 토큰을 들 수 있고 이 게이트는 초록이었다(변이로 실측했다).
perms="$(python3 "$(dirname "$0")/pulse-workflow-permissions.py" "$WF")"
perm_blocks="$(printf '%s' "$perms" | tr '|' '\n' | command grep -c . || true)"
perm_other="$(printf '%s' "$perms" | tr '|' '\n' | command grep -vcx 'contents=read' || true)"
if [ "$perm_blocks" -ge 1 ] && [ "$perm_other" = "0" ]; then
  echo "  ok  permissions 블록 ${perm_blocks} 개 전부 → contents=read"
else
  _fail "permissions 블록이 ${perm_blocks} 개이고 contents=read 가 아닌 블록 ${perm_other} 개: [${perms}] — 감시의 반경을 넓히지 않는다(job 수준은 최상위를 덮는다)"
fi

echo "== ⓓ 실행되는 run 이 실패를 **전파**한다"
# 호출 줄의 **존재**만 보면(ⓑ) 호출 뒤에 `|| true` 를 붙인 판본이 통과한다 — 술어는 돌지만 그
# 판정이 job 의 코드에 닿지 않고 매 주기 초록이다(Codex r1 ⑤ 가 변이로 실측했다).
for token in '|| true' '|| :' 'set +e' '|| exit 0' '; true'; do
  n="$(_body "$WF" | command grep -cF "$token" || true)"
  if [ "$n" = "0" ]; then
    echo "  ok  '${token}' → 0"
  else
    _fail "'${token}' 가 ${n} 번 있다 — 실패를 삼키면 술어가 돌아도 job 은 초록이다"
  fi
done

# 각 술어의 종료 코드가 **변수로 잡히고 그 변수가 exit 에 쓰인다**. 「`||` 가 없다」로 적을 수
# 없는 사유: 두 축을 한 step 에서 재려면(④) 코드를 잡아야 하고 그 꼴은 `||` 를 쓴다. 그래서
# 금지가 아니라 **잡아서 전파하는 꼴의 존재**를 요구한다.
for script in 'pulse-check' 'prod-cert-check'; do
  var="$(_body "$WF" | sed -nE "s@^.*[.]/tools/${script}[.]sh[^|]*[|][|][[:space:]]*(rc_[A-Za-z_]+)=[\$][?][[:space:]]*\$@\1@p" | head -1)"
  if [ -z "$var" ]; then
    _fail "${script}.sh 의 종료 코드를 rc_* 변수로 잡는 줄이 없다 — 실패가 전파되는지 알 수 없다"
    continue
  fi
  if _body "$WF" | command grep -qE "exit \"[\$]\{?${var}\}?\""; then
    echo "  ok  ${script}.sh → ${var} 로 잡고 exit 로 전파"
  else
    _fail "${var} 가 exit 에 쓰이지 않는다 — 잡은 코드를 버리면 삼킨 것과 같다"
  fi
done

echo "== ⓔ 인증서 임계가 운영의 값과 **같다**"
# Codex r1 ③ — 워크플로가 임계를 주지 않아 `prod-cert-check.sh` 의 기본값 21 이 섰고, 운영은
# 구매 인증서라 runbook §4.7-4 가 30 을 쓴다. **9 일이 밖에서 보이지 않는** 상태였다. 두 자리의
# 수를 **집합 등식**으로 묶는다 — 어느 쪽을 고쳐도 다른 쪽을 고치지 않으면 붉는다.
#
# 범위를 `--min-days <수>` 라는 **실행 꼴**로 한정한다(산문의 「30일」까지 세면 보존 기간 같은
# 무관한 수가 섞인다). 양쪽이 **각각 한 값**이어야 한다 — 두 값이면 어느 것이 운영의 값인지 이
# 게이트가 말할 수 없고, 그 상태를 통과시키면 등식이 「아무 값이나 하나는 같다」로 약해진다.
RUNBOOK="docs/runbook/m7-7f-production.md"
_min_days() { command grep -oE '[-][-]min-days[[:space:]]+[0-9]+' | command grep -oE '[0-9]+' | sort -u; }
if [ ! -f "$RUNBOOK" ]; then
  _fail "runbook 이 없다: $RUNBOOK — 임계 등식을 잴 수 없다"
else
  wf_days="$(_body "$WF" | _min_days)"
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
# 초록은 「막았다」가 아니라 「재지 않았다」와 같은 값이다.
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
  # **따옴표 꼴도 잡히는지 잰다** — 패턴을 넓혔으면 그 넓힘이 실제로 무언가를 잡는지 보여야 한다.
  # 이 대조가 없으면 넓힌 패턴과 안 넓힌 패턴이 측정에서 같은 값이다.
  _mutate_and_expect_red '따옴표 친 "if": 를 심는다' \
    's|^    steps:$|    steps:\n      - "if": false\n        run: "true"|'
  _mutate_and_expect_red "술어 호출을 지운다" \
    's|^          ./tools/pulse-check.sh.*$|          true|'
  _mutate_and_expect_red "cron 을 지운다" '/^    - cron:/d'
  _mutate_and_expect_red "permissions 를 넓힌다(최상위)" \
    's|^  contents: read$|  contents: read\n  issues: write|'
  # Codex r1 ⑤ — 이 둘이 **앞 판에서 초록이었다.** 호출의 존재와 최상위 permissions 만 보던
  # 술어는 ⓐ 실패를 삼키는 한 줄과 ⓑ job 수준 쓰기 권한을 둘 다 통과시켰다.
  _mutate_and_expect_red "실패를 삼킨다(|| true)" \
    's@^          ./tools/pulse-check.sh.*$@          ./tools/pulse-check.sh --origin "$BIDVECTOR_PUBLIC_ORIGIN" || true@'
  _mutate_and_expect_red "잡은 코드를 버린다(exit 0)" \
    's|^          exit "$rc_cert"$|          exit 0|'
  _mutate_and_expect_red "job 수준 permissions 를 넓힌다" \
    's|^  pulse:$|  pulse:\n    permissions:\n      contents: write|'
  # Codex r1 ③ — 임계를 운영(runbook §4.7-4)과 어긋나게 하면 붉어야 한다. 앞 판에는 이 축의
  # 게이트가 **없었고**, 그래서 기본값 21 과 운영의 30 이 갈린 채 초록이었다.
  _mutate_and_expect_red "인증서 임계를 운영과 어긋나게 한다" \
    's|--min-days 30|--min-days 21|'
fi

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-workflow-check: FAIL ${FAILS}" >&2
  exit 1
fi
echo "pulse-workflow-check: OK"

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
perms="$(python3 - "$WF" <<'PY'
import sys, re
lines = [l for l in open(sys.argv[1]) if not re.match(r"^\s*#", l)]
out, inside = [], False
for l in lines:
    if re.match(r"^permissions:\s*$", l):
        inside = True
        continue
    if inside:
        m = re.match(r"^  ([A-Za-z-]+):\s*(\S+)\s*$", l)
        if not m:
            break
        out.append(f"{m.group(1)}={m.group(2)}")
print(",".join(sorted(out)))
PY
)"
if [ "$perms" = "contents=read" ]; then
  echo "  ok  permissions → ${perms}"
else
  _fail "permissions 가 contents=read 하나가 아니다: [${perms}] — 감시의 반경을 넓히지 않는다"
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
    's|^        run: ./tools/pulse-check.sh.*$|        run: "true"|'
  _mutate_and_expect_red "cron 을 지운다" '/^    - cron:/d'
  _mutate_and_expect_red "permissions 를 넓힌다" \
    's|^  contents: read$|  contents: read\n  issues: write|'
fi

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-workflow-check: FAIL ${FAILS}" >&2
  exit 1
fi
echo "pulse-workflow-check: OK"

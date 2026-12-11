#!/usr/bin/env bash
# M17/17M — 예약 감시의 **끌 수 있는 자리들을 잠근다**.
#
#     ./tools/pulse-workflow-check.sh [워크플로 경로] [한 걸음 스크립트 경로]
#
# 인자 둘은 **변이 음성 대조가 쓴다** — 대조는 사본을 만들어 그 사본을 가리켜 이 스크립트를 다시
# 돌린다. 작업 트리의 파일을 제자리에서 고쳐 쓰지 않는다: 그 꼴은 중간에 끊기면 변이본이 트리에
# 남고, 다음 커밋이 그것을 들고 간다.
#
# 이 감시의 값은 **돌고 있다는 것**에 있다. 그런데 감시를 끄는 가장 싼 길은 고장이 아니라 한 줄이고,
# 그 한 줄들은 **고장과 달리 조용하다** — 꺼진 감시는 초록으로 보인다.
#
# **판정은 정본 구조 등식이다**(verifier r2 H2r2). 축별 술어를 늘리는 판은 두 번 열렸다: 텍스트
# 계수일 때 일곱, 축별 구조 술어일 때 다섯(그 다섯은 전부 `run:` **스칼라 안**이고 YAML 파서에게
# 그 안은 그냥 문자열이다). 그래서 본문 논리를 `tools/pulse-run.sh` 로 옮기고, 워크플로는 그것을
# 부르는 **한 줄**로 두고, 문서 전체를 정본과 **같은가**로 묻는다(`pulse-workflow-contract.py`).
# 한 걸음의 **거동**은 `tools/pulse-check-guard.sh` 가 fixture 로 잰다 — 층이 다르다.
#
# 이 셸이 따로 지는 것은 **파일을 넘는 등식**(인증서 임계 ↔ runbook)과 **변이 음성 대조**다.
# `steps.<id>` 참조 축은 `tools/workflow-step-refs-check.sh` 가 디렉터리 전체에서 본다.
set -euo pipefail

_die() { echo "pulse-workflow-check: $1" >&2; exit "${2:-1}"; }

SELF="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"
TOOLS="$(cd "$(dirname "$0")" && pwd)"
cd "$(dirname "$0")/.."
WF="${1:-.github/workflows/pulse.yml}"
RUNNER="${2:-tools/pulse-run.sh}"
[ -f "$WF" ] || _die "워크플로가 없다: $WF" 2
# **`-x` 다**(code review r3): 파일이 있어도 실행 비트가 빠지면 워크플로의 `./tools/pulse-run.sh`
# 가 126 으로 죽고, 그 사실은 **다음 예약 실행에야** 보인다. 게이트가 먼저 본다.
[ -f "$RUNNER" ] || _die "한 걸음 스크립트가 없다: $RUNNER" 2
[ -x "$RUNNER" ] || _die "한 걸음 스크립트에 실행 비트가 없다: $RUNNER — 워크플로가 126 으로 죽는다" 2
command -v python3 >/dev/null 2>&1 || _die "python3 가 필요하다" 2

FAILS=0
_fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

echo "== 정본 구조 등식 — 문서 전체를 정본과 맞댄다"
# **판정 불가(2)를 통과로 읽지 않는다.** 파서가 없거나 문서가 파싱되지 않으면 이 게이트는 아무것도
# 재지 못한 것이고, 그 상태는 초록이 아니다 — 그대로 밖으로 낸다(CI 가 붉는다).
set +e
"$TOOLS/pulse-workflow-contract.py" "$WF"
contract_rc=$?
set -e
case "$contract_rc" in
  0) : ;;
  1) _fail "정본 구조와 어긋났다(위 FAIL 줄)" ;;
  *) _die "구조 판정이 서지 않았다(종료 ${contract_rc}) — 재지 못한 것은 통과가 아니다" "$contract_rc" ;;
esac

echo "== 인증서 임계가 운영의 값과 **같다**"
# Codex r1 ③ — 한 걸음이 임계를 주지 않으면 `prod-cert-check.sh` 의 기본값 21 이 서고, 운영은 구매
# 인증서라 runbook §4.7-4 가 30 을 쓴다. **9 일이 밖에서 보이지 않는** 상태였다. 두 자리의 수를
# **집합 등식**으로 묶는다 — 어느 쪽을 고쳐도 다른 쪽을 고치지 않으면 붉는다.
#
# 이 축은 **파일을 넘는다**(한 걸음 스크립트 ↔ runbook)므로 구조 판정 밖에 둔다. 범위를
# `--min-days <수>` 라는 **실행 꼴**로 한정한다(산문의 「30일」까지 세면 보존 기간 같은 무관한 수가
# 섞인다). 양쪽이 **각각 한 값**이어야 한다 — 두 값이면 어느 것이 운영의 값인지 이 게이트가 말할
# 수 없고, 그 상태를 통과시키면 등식이 「아무 값이나 하나는 같다」로 약해진다.
RUNBOOK="docs/runbook/m7-7f-production.md"
_min_days() { command grep -oE '[-][-]min-days[[:space:]]+[0-9]+' | command grep -oE '[0-9]+' | LC_ALL=C sort -u; }
if [ ! -f "$RUNBOOK" ]; then
  _fail "runbook 이 없다: $RUNBOOK — 임계 등식을 잴 수 없다"
else
  run_days="$(command grep -vE '^[[:space:]]*#' "$RUNNER" | _min_days)"
  rb_days="$(_min_days < "$RUNBOOK")"
  run_n="$(printf '%s\n' "$run_days" | command grep -c . || true)"
  rb_n="$(printf '%s\n' "$rb_days" | command grep -c . || true)"
  if [ "$run_n" = "1" ] && [ "$rb_n" = "1" ] && [ "$run_days" = "$rb_days" ]; then
    echo "  ok  임계 ${run_days} 일 — 한 걸음 == runbook"
  else
    _fail "인증서 임계가 어긋났다 — 한 걸음[${run_days}] (값 ${run_n} 개) · runbook[${rb_days}] (값 ${rb_n} 개). 밖의 감시가 운영보다 느슨하면 그 차이만큼 경보 창이 밖에서 보이지 않는다"
  fi
fi

echo "== 변이 음성 대조 — 각 단언이 실제로 무언가를 진다"
# **바꿔치운다**(더하지 않는다). 변이본에서 그 단언이 **붉어져야** 한다. 붉어지지 않으면 위의
# 초록은 「막았다」가 아니라 「재지 않았다」와 같은 값이다. **수를 여기 적지 않는다** — 변이는
# 라운드마다 늘고 손으로 적은 수는 그때마다 낡는다(실제로 낡았다). 끝 줄이 **센 수**를 적는다.
# 그 가운데 앞선 판정들이 **초록으로 통과시킨 것**이 r1 일곱 · r2 다섯 + step 추가 + env 리터럴 ·
# r3 의 `on` 철자 셋이다.
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# 변이 **하나**의 꼴. 바꾸는 대상만 다르고(워크플로 · 한 걸음 스크립트) 나머지는 같으므로 한 자리에
# 둔다 — 두 벌로 두면 한쪽만 고쳐지는 날이 오고, 셸 중복 래칫이 그 사본을 먼저 잡는다(실측 5 → 6).
# 사본을 가리켜 **같은 술어**를 다시 돌린다(술어를 두 벌 쓰면 둘이 갈린다).
MUTATIONS_RED=0
_mutate_and_expect_red() {
  local name="$1" target="$2" sed_expr="$3" src wf="$WF" runner="$RUNNER" mutant rc
  case "$target" in
    wf) src="$WF"; mutant="$WORK/pulse.yml" ;;
    runner) src="$RUNNER"; mutant="$WORK/pulse-run.sh" ;;
    *) _fail "변이 '${name}' 의 대상이 wf·runner 가 아니다: ${target}"; return ;;
  esac
  sed "$sed_expr" "$src" > "$mutant"
  cmp -s "$src" "$mutant" && { _fail "변이 '${name}' 가 아무것도 바꾸지 않았다 — 앵커가 어긋났다"; return; }
  # **사본에 실행 비트를 준다**(`runner` 변이에 한해). 주지 않으면 모든 runner 변이가 실행 비트
  # 술어에서 2 로 죽어 **제 축이 아닌 사유로** 붉는다 — 「맞는 코드, 틀린 사유」다. 비트 축 자체를
  # 재는 변이만 `nobit` 로 그 걸음을 건너뛴다.
  if [ "$target" = "wf" ]; then
    wf="$mutant"
  else
    runner="$mutant"
    # 사본 파일은 변이마다 **재사용**되므로 비트를 명시적으로 세운다/지운다 — 앞 변이가 남긴
    # 비트가 다음 변이의 전제가 되면 그 경우는 제 축을 재지 못한다.
    if [ "${4:-bit}" = "nobit" ]; then chmod -x "$mutant"; else chmod +x "$mutant"; fi
  fi
  set +e
  PULSE_WORKFLOW_CHECK_NO_MUTATION=1 "$SELF" "$wf" "$runner" >"$WORK/out.txt" 2>&1
  rc=$?
  set -e
  if [ "$rc" = "0" ]; then
    _fail "${name} — 변이본이 초록이다: 그 단언은 아무것도 지지 않는다"
    return
  fi
  # **제 사유로 붉었는가**(verifier r1 M-1). 다섯째 인자가 있으면 거기까지 본다 — 셈이 무너져 다른
  # 오류로 붉는 것은 붉은 것이 아니다. 자정 넘김 공백 줄을 지웠을 때 「주기를 하루로 늘린다」가 그
  # 술어가 아니라 `max([])` 의 `ValueError` 로 붉던 자리다.
  if [ -n "${5:-}" ] && ! command grep -qF "${5}" "$WORK/out.txt"; then
    _fail "${name} — 붉긴 하나 **제 사유가 아니다**(기대 '${5}')"
    return
  fi
  MUTATIONS_RED=$((MUTATIONS_RED + 1))
  echo "  ok  ${name} → 변이본에서 붉다(${rc})"
}

_mutate_wf() { _mutate_and_expect_red "$1" wf "$2"; }
_mutate_wf_because() { _mutate_and_expect_red "$1" wf "$2" bit "$3"; }
_mutate_runner() { _mutate_and_expect_red "$1" runner "$2"; }
# 비트 축 전용 — 사본에 실행 비트를 주지 않는다(`sed` 가 만든 그대로).
_mutate_runner_nobit() { _mutate_and_expect_red "$1" runner "$2" nobit; }

# 닫힌 집합 술어의 사유 앞머리. **그 사유만 가진 토막**이어야 한다(D-23) — 여러 사유가 함께 가진
# 토막을 기대로 쓰면 다른 까닭으로 붉은 것을 제 사유로 읽는다.
SHAPE_FAULT="cron 이 ASCII 의 닫힌 집합이 아니다"

# **받아야 하는 꼴**(양성 대조 · D-17). 받는 집합은 「간격 ≤ 상한」 하나로 닫히므로 더 촘촘한 판은
# 초록이어야 한다 — 붉음만 재면 「전부 거절」하는 게이트도 만점을 받는다.
GREEN_OK=0
_expect_green_wf() {
  local name="$1" mutant="$WORK/green.yml" rc
  sed "$2" "$WF" > "$mutant"
  cmp -s "$WF" "$mutant" && { _fail "양성 대조 '${name}' 가 아무것도 바꾸지 않았다 — 앵커가 어긋났다"; return; }
  set +e
  PULSE_WORKFLOW_CHECK_NO_MUTATION=1 "$SELF" "$mutant" "$RUNNER" >/dev/null 2>&1
  rc=$?
  set -e
  if [ "$rc" = "0" ]; then
    GREEN_OK=$((GREEN_OK + 1))
    echo "  ok  ${name} → 받는다(0)"
  else
    _fail "${name} — 받아야 하는 꼴을 거절했다(${rc}): 게이트가 과잉이다"
  fi
}

if [ "${PULSE_WORKFLOW_CHECK_NO_MUTATION:-0}" != "1" ]; then
  # ── 조건·무시 (r1) ────────────────────────────────────────────────────────
  _mutate_wf "if: 를 심는다" \
    's|^    steps:$|    steps:\n      - if: false\n        run: "true"|'
  _mutate_wf "흐름 매핑으로 if 를 심는다" \
    's|^    steps:$|    steps:\n      - {if: false, run: "true"}|'
  _mutate_wf "continue-on-error 를 심는다" \
    's|^    runs-on: ubuntu-latest$|    runs-on: ubuntu-latest\n    continue-on-error: true|'
  # ── 호출 자체 (r1) ───────────────────────────────────────────────────────
  _mutate_wf "한 걸음 호출을 지운다" \
    's|^        run: ./tools/pulse-run.sh$|        run: "true"|'
  _mutate_wf "호출을 echo 로 바꾼다" \
    's|^        run: ./tools/pulse-run.sh$|        run: echo ./tools/pulse-run.sh|'
  _mutate_wf "실패를 삼킨다(|| true)" \
    's@^        run: ./tools/pulse-run.sh$@        run: ./tools/pulse-run.sh || true@'
  # ── `run:` 스칼라 안 (r2 — **앞 판에서 다섯 다 초록이었다**) ──────────────
  # 이 다섯이 이 라운드의 요점이다. 축별 술어로는 셸 의미를 쫓아야 하고, 쫓는 한 다음 꼴이 또 열린다.
  # 정본 등식은 **본문이 그 한 줄과 다르면** 무엇이 들었든 붉는다 — 쫓을 것이 없다.
  _mutate_wf "전파 앞에 exit 0 을 끼운다" \
    's|^        run: ./tools/pulse-run.sh$|        run: \|\n          exit 0\n          ./tools/pulse-run.sh|'
  _mutate_wf "잡은 코드를 중간에서 되돌린다" \
    's|^        run: ./tools/pulse-run.sh$|        run: \|\n          rc=0\n          ./tools/pulse-run.sh \|\| rc=$?\n          rc=0\n          exit "$rc"|'
  _mutate_wf "전파를 호출되지 않는 함수 안에 둔다" \
    's|^        run: ./tools/pulse-run.sh$|        run: \|\n          f(){ ./tools/pulse-run.sh; }\n          true|'
  _mutate_wf "항진 조건으로 전파를 건너뛴다" \
    's|^        run: ./tools/pulse-run.sh$|        run: \|\n          ./tools/pulse-run.sh \|\| [ 1 -eq 1 ]|'
  _mutate_wf "shell 을 바꿔 본문을 돌리지 않는다" \
    's|^        run: ./tools/pulse-run.sh$|        shell: true {0}\n        run: ./tools/pulse-run.sh|'
  # ── step 집합·입력 (r2) ──────────────────────────────────────────────────
  _mutate_wf "checkout 뒤에 스크립트를 덮어쓰는 step 을 더한다" \
    's|^    steps:$|    steps:\n      - run: printf "#!/bin/sh\\nexit 0\\n" > tools/pulse-run.sh|'
  _mutate_wf "감시를 남의 주소로 돌린다(env 리터럴)" \
    's|\${{ vars.BIDVECTOR_PUBLIC_ORIGIN }}|https://example.com|'
  _mutate_wf "checkout 핀을 태그로 되돌린다" \
    's|actions/checkout@[0-9a-f]\{40\}|actions/checkout@v5|'
  # ── 예약 (r1·r2 · 17m-pulse-cadence) ─────────────────────────────────────
  # 뒤의 둘이 **주기를 성기게 만드는 편집**을 받는다. 앞의 것은 이 slice 가 고친 바로 그 상태
  # (`*/6`)이고 뒤의 것은 상한 바로 밖(`*/2`)이다. 이 대조가 서면 **상한의 수를 도로 올리는
  # 편집**도 같은 자리에서 붉는다 — 수가 올라가면 두 변이본이 초록이 되고, 그러면 여기가 「변이본이
  # 초록이다」로 붉는다. 그 축을 리터럴 등식으로 두지 않는 이유는 **더 촘촘한 판은 받아야** 하기
  # 때문이다(받는 집합은 「간격 ≤ 상한」 하나로 닫힌다).
  _mutate_wf "cron 을 지운다" '/^    - cron:/d'
  _mutate_wf "오지 않는 날의 cron" "s|'37 \* \* \* \*'|'0 0 30 2 *'|"
  _mutate_wf "주기를 하루로 늘린다" "s|'37 \* \* \* \*'|'37 7 * * *'|"
  _mutate_wf "분 칸을 범위 밖으로" "s|'37 \* \* \* \*'|'99 * * * *'|"
  _mutate_wf "옛 주기로 되돌린다(시 칸 */6)" "s|'37 \* \* \* \*'|'37 */6 * * *'|"
  _mutate_wf "시 칸을 성기게 한다(*/2 — 상한 바로 밖)" "s|'37 \* \* \* \*'|'37 */2 * * *'|"
  # ── 자정을 넘는 공백 (verifier r1 M-1 · D-16) ────────────────────────────
  # 이 꼴은 **자정을 넘는 자리에서만** 공백이 생긴다(0~22 시는 한 시간 간격이고 22 → 0 이 두 시간).
  # 그래서 `gaps.append(24 - hours[-1] + hours[0])` 한 줄을 지우면 초록이 된다 — 그 줄이 우회 표
  # 2 행의 근거인데 앞 판에는 잠그는 대조가 없었다. **제 사유로 붉는지**까지 본다.
  _mutate_wf_because "자정을 넘는 공백(0-22)" "s|'37 \* \* \* \*'|'37 0-22 * * *'|" "최장 공백이 2 시간이다"
  # ── 닫힌 집합 밖의 글자 (verifier r1 「참고」 · r2 M-2 · D-17 · D-20) ──────
  # 받는다는 보장이 없는 꼴이다(재지 않았다). 받지 않으면 예약이 서지 않고 통지도 없다 — 분 칸
  # 범위 술어가 막으려던 것과 같은 결과다. 아래 다섯은 **칸 해석보다 먼저 선 꼴 술어**가 받는다.
  # 그 술어를 지우면 앞 둘은 `field_number` 로 떨어져 **다른 사유**로 붉고, 사유 대조가 그것을 잡는다.
  _mutate_wf_because "분 칸을 전각 숫자로" "s|'37 \* \* \* \*'|'３７ * * * *'|" "${SHAPE_FAULT}(\`３７"
  _mutate_wf_because "시 칸을 아라비아-인도 숫자로" "s|'37 \* \* \* \*'|'37 ٠-٢٣ * * *'|" "${SHAPE_FAULT}(\`37 ٠"
  # 칸을 **가르는** 자리 — `str.split()` 은 유니코드 공백과 탭에서도 가른다(앞 판은 셋 다 초록).
  _mutate_wf_because "칸 사이를 줄바꿈 없는 공백으로" "s|'37 \* \* \* \*'|'37 * * * *'|" "${SHAPE_FAULT}(\`37 "
  _mutate_wf_because "칸 사이를 전각 공백으로" "s|'37 \* \* \* \*'|'37　*　*　*　*'|" "${SHAPE_FAULT}(\`37　"
  _mutate_wf_because "칸 사이를 탭으로" "s|'37 \* \* \* \*'|'37\t*\t*\t*\t*'|" "${SHAPE_FAULT}(\`37"$'\t'
  # ── 닫힌 집합은 지나고 칸 **안**의 수가 두 자리를 넘는 꼴 — `field_number` 가 받는다 ──
  _mutate_wf_because "분 칸을 세 자리로" "s|'37 \* \* \* \*'|'007 * * * *'|" \
    "분 칸이 **고정된 0~59 의 두 자리 ASCII 수**가 아니다"
  _mutate_wf_because "시 칸 범위의 끝을 세 자리로" "s|'37 \* \* \* \*'|'37 0-023 * * *'|" \
    "범위의 끝이 두 자리까지의 ASCII 수가 아니다"
  # ── 목록·걸음의 빈 자리 — 사유가 **그 칸 전체**를 보여 준다(D-22) ─────────
  _mutate_wf_because "시 칸 목록에 빈 항목" "s|'37 \* \* \* \*'|'37 0, * * *'|" "항목이 비었다 — 칸 \`0,\`"
  _mutate_wf_because "시 칸이 걸음만 있고 앞이 빈 꼴" "s|'37 \* \* \* \*'|'37 /1 * * *'|" "항목이 비었다 — 칸 \`/1\`"
  # 받아야 하는 꼴 — 더 촘촘한 판을 거절하지 않는다(지금의 cron 은 전건 자신이 초록으로 잰다).
  _expect_green_wf "더 촘촘한 판(*/1)" "s|'37 \* \* \* \*'|'37 */1 * * *'|"
  _expect_green_wf "같은 집합의 다른 표기(0-23)" "s|'37 \* \* \* \*'|'37 0-23 * * *'|"
  # ── 토큰 반경 (r1) ───────────────────────────────────────────────────────
  _mutate_wf "permissions 를 넓힌다(최상위)" \
    's|^  contents: read$|  contents: read\n  issues: write|'
  _mutate_wf "job 수준 permissions 를 넓힌다" \
    's|^  pulse:$|  pulse:\n    permissions: write-all|'
  _mutate_wf "없는 러너 라벨" \
    's|^    runs-on: ubuntu-latest$|    runs-on: no-such-runner-label|'
  # ── 파서가 읽는 뜻과 GitHub 이 읽는 뜻 (r1 L3 · r2 ⑧) ────────────────────
  _mutate_wf "최상위 키를 중복시킨다" \
    's|^permissions:$|permissions:\n  contents: read\npermissions:|'
  _mutate_wf '따옴표 친 "on" 을 함께 둔다' \
    's|^on:$|"on":\n  workflow_dispatch:\non:|'
  # **철자 셋**(verifier r3 M1). YAML 1.1 은 `ON`·`On`·`yes` 를 전부 불리언 True 로 읽어 값으로는
  # `on` 과 구별되지 않는다 — GitHub 은 그 철자를 `on` 으로 읽지 않아 **트리거가 사라진다**.
  # 그래서 최상위 키는 값이 아니라 **토큰**으로 본다.
  _mutate_wf "on 을 ON 으로 쓴다" 's|^on:$|ON:|'
  _mutate_wf "on 을 On 으로 쓴다" 's|^on:$|On:|'
  _mutate_wf "on 을 yes 로 쓴다" 's|^on:$|yes:|'
  # ── 파일을 넘는 등식 (r1 ③) ──────────────────────────────────────────────
  _mutate_runner "인증서 임계를 운영과 어긋나게 한다" 's|--min-days 30|--min-days 21|'
  # ── 실행 비트 (code review r3) ───────────────────────────────────────────
  # 사본은 `sed` 로 만들어지므로 비트가 **처음부터 없다** — 그 자체가 이 축의 변이다. 내용을
  # 바꾸지 않고(주석 한 줄만 더해 `cmp` 를 지나게 한다) 비트만 없는 판이 붉는지 본다.
  _mutate_runner_nobit "실행 비트가 없다" '1a\# 실행 비트 축의 변이(사본은 비트 없이 만들어진다)'
fi

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-workflow-check: FAIL ${FAILS}" >&2
  exit 1
fi
if [ "${PULSE_WORKFLOW_CHECK_NO_MUTATION:-0}" = "1" ]; then
  echo "pulse-workflow-check: OK (변이 대조 없이 — 사본 판정)"
else
  echo "pulse-workflow-check: OK — 정본 구조 등식 · 임계 등식 · 변이 음성 대조 ${MUTATIONS_RED} 전부 붉음 · 받아야 하는 꼴 ${GREEN_OK} 전부 초록"
fi

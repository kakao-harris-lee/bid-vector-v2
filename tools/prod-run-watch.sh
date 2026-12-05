#!/usr/bin/env bash
# M17/17K — 주기 갈래의 **마지막 실행이 얼마나 오래됐는가**를 재고, 상태가 바뀔 때만 운다.
#
#     ./tools/prod-run-watch.sh --env-file <경로> --state-dir <경로> --backup-dir <경로> \
#                               [--relay-env-file <경로>] [--dry-run]
#
# 왜 있는가(runbook §8.6 · `OPEN-17G-NO-MISSED-RUN-ALERT`): 지금의 경보는 **돌다가 실패한 것**만
# 안다. 타이머가 뜨지 않으면 service 가 돌지 않고 **돌지 않은 service 는 실패하지 않는다.** host 가
# 며칠 멈췄다 돌아오면 `Persistent=true` 의 따라잡기 run 이 **`exit 0` 으로** 끝나 이틀치만 메우고
# 조용하다(17G 실측). 재는 것을 「실패했는가」에서 「마지막 실행이 얼마나 오래됐는가」로 바꾼다.
#
# **systemd 는 역사를 갖지 않는다.** `systemctl show` 가 주는 것은 **마지막 run 한 번**의 결과이고,
# 그 run 이 미룸(`4`)이면 그 앞의 성공이 언제였는지 systemd 는 모른다. 그래서 이 스크립트가
# 갈래마다 **마지막 실행 시각을 단조 장부로** 쥔다(상태 파일) — 그것이 「미룸 사흘」과 「성공 한 번」을
# 가르는 자리다.
#
# **문턱에 손으로 적은 수가 없다.** 갈래마다
#     2 × (그 unit 의 OnCalendar 최대 연속 간격) + TimeoutStartSec(없으면 0) + (감시 자신의 최대 간격)
# 이고, 간격은 **systemd 가 계산한다**(`systemd-analyze calendar` — 쉼표 목록·요일 지정·시간대를
# 우리가 해석하지 않는다. 달력 문법 파서를 손으로 쓰면 그 열거가 다음 꼴에서 열린다).
#
# **보내는 것은 갈래 이름 · 마지막 실행 시각 · 뒤처짐 일수뿐이다**(runbook §9.5 의 규칙 그대로).
# 문면은 이 스크립트가 만들지 않는다 — `tools/prod-alert-telegram.sh` 의 `--missed-run`·`--recovered`
# 가 고정 틀을 갖고 있고 **거기에는 문면 인자가 없다**(호출자가 칸을 넓힐 수 없는 자리가 구조다).
#
# **운영 잠금을 쥐는 자리는 하나뿐이다.** 감시 전체가 반입·백업과 직렬화되면 그 창이 곧 사각이라
# 자기 배제 잠금(`prod.run-watch.excl.lock`)만 처음에 쥔다. 자료 축은 운영 스택에 **일회 컨테이너를
# 띄우므로** 그 짧은 동안만 프로젝트 잠금을 쥐고(반입과 겹치면 **건너뛴다** — 울리지 않고 앞 상태를
# 그대로 둔다), 축 A 는 그 결과와 무관하게 판정된다.
#
# **읽기만 한다**: 운영 DB 쓰기 0 · 수집 0 · 공백 메우기 0(메우는 것은 사람이고 runbook §14.7 이다).
#
# 종료 코드(runbook §9.6 의 표가 정본):
#   0 평가했다(전이가 있었으면 보냈다) · 2 미뤘다(다른 감시 run 이 돈다) · 3 전제 실패 ·
#   4 보내야 했는데 보내지 못했다 · 5 상태 파일을 쓰지 못했다.
set -euo pipefail
# 날짜·달력 도구의 답이 로캘을 타지 않게 한다 — `systemd-analyze` 의 요일 이름과 `date -d` 의
# 해석이 두 host 에서 같아야 문턱이 같은 수로 선다.
export LC_ALL=C

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

_die() { echo "run-watch: $1" >&2; exit "${2:-3}"; }
# 값 없는 플래그는 **3**(전제 실패) — 형제 래퍼와 같은 자리다.
_need() { [ "$#" -ge 2 ] || _die "$1 값이 없다" 3; }

# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

# **감시 대상의 기대 집합은 등재본이다**(D-10). 깔린 것 전수만 보면 **안 깔린 갈래가 조용히 빠지고**
# (그것이 이 slice 가 닫으려는 바로 그 사각이다), 등재본만 보면 새로 깔린 열셋째가 안 보인다.
# 둘을 **합집합으로 감시하고 차집합을 말한다** — 양쪽이 다 드러난다. 등재본 ↔ runbook 타이머 블록의
# 등식은 `tools/prod-guards-check.sh` 가 잰다.
#
# 그래서 이 파일에 **감시 대상의 열거**가 리터럴로 없다. 이름이 리터럴인 자리는 넷이고 전부 열거가
# 아니라 **역할 연결**이다 — 자기 갈래(`SELF_UNIT`) · 자료 갈래 둘(17C 의 `CollectionBranch` 와의
# 대응) · 백업 파일 축(`bidvector-backup`). 그 넷을 운영자가 rename 하면 등재본·runbook 을 같이
# 고쳐도 **그 축이 조용히 빠지므로**, 가드가 이 파일에서 뽑은 이름 집합을 등재본 멤버십으로 묶는다
# (뽑은 수까지 찍는다 — 0 개를 뽑고 초록인 판을 막는다).
UNITS_FILE="$REPO_ROOT/config/quality/run-watch-units.txt"
SELF_UNIT=bidvector-run-watch
# 발송기는 **이 저장소의 것**이다. 감시는 compose 를 읽으므로 `<저장소>` 안에서 돌고(§8.7 의 백업
# 래퍼와 같은 사유), `OnFailure=` 템플릿이 쓰는 `/usr/local/lib` 사본과는 다른 자리다 — 둘은 같은
# 파일의 사본이고 반입 뒤 「운영 자리 사본 갱신」(runbook §3)이 그 둘을 맞춘다.
ALERT_SCRIPT="$REPO_ROOT/tools/prod-alert-telegram.sh"
STATE_FILE_NAME=run-watch.state
STATE_FILE_VERSION=1
WATCH_LOCK_PROJ=run-watch.excl
# 자료 축을 지는 일회 컨테이너의 접미와 그 러너가 받는 플래그. **운영자가 보는 표면**이라 runbook
# §9.6 이 같은 값을 들고, 가드가 argv **항목열**을 등식으로 잠근다.
ONEOFF_SUFFIX=app-run-freshness-report
RUNNER_FLAG=--bidvector.freshness-report.mode=once

ENVF="" STATE="" BACKUP_DIR="" RELAY_ENVF=/etc/bidvector-v2/relay.env DRY="" PROJECT=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --backup-dir) _need "$@"; BACKUP_DIR="$2"; shift 2 ;;
    --relay-env-file) _need "$@"; RELAY_ENVF="$2"; shift 2 ;;
    # 형제 래퍼와 같은 자리다 — 기본값과 다른 compose 프로젝트를 쓰는 host 에서 **잠금 · 일회 이름 ·
    # 해석된 프로젝트 셋이 같은 값을 보게** 한다(`prod-restore-check.sh` 의 사유 그대로).
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --dry-run) DRY=1; shift ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$BACKUP_DIR" ] \
  || _die "사용법: $0 --env-file <경로> --state-dir <경로> --backup-dir <경로> [--relay-env-file <경로>] [--project <이름>] [--dry-run]" 3
# **문턱 인자가 없다**(유도) · **대상 열거 인자가 없다**(등재본 ∪ 깔린 것) · **문면 인자가 없다**
# (발송기의 고정 틀). 이 셋이 없는 것이 이 slice 의 값 획득 축 표에 적힌 경계다.

for _t in systemctl systemd-analyze date mktemp flock docker jq; do
  command -v "$_t" >/dev/null 2>&1 || _die "${_t} 가 필요하다" 3
done
unset _t
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: ${ENVF}" 3
[ -d "$STATE" ] || _die "상태 디렉터리가 없거나 디렉터리가 아니다: ${STATE} — 만들지 않는다(자리를 잘못 대면 장부가 0 에서 다시 선다)" 3
[ -d "$BACKUP_DIR" ] || _die "백업 디렉터리가 없거나 디렉터리가 아니다: ${BACKUP_DIR}" 3
[ -r "$UNITS_FILE" ] || _die "감시 대상 등재본을 읽지 못했다: ${UNITS_FILE}" 3
[ -x "$ALERT_SCRIPT" ] || _die "발송기가 없거나 실행 권한이 없다: ${ALERT_SCRIPT}" 3

# ── 잠금 — 감시끼리 배제한다(운영 잠금은 자료 축에서만, 짧게) ──────────────────
# `_prod_project_lock <이름>` 이 만드는 파일은 `prod.<이름>.lock` 이다(그 술어의 정의).
if ! _prod_project_lock "$WATCH_LOCK_PROJ"; then
  if [ -n "${_PROD_LOCK_BUSY:-}" ]; then
    # **미룸이 운다**(`10-defer.conf` 를 두지 않는다 — 백업과 같은 판단). 이 창을 놓친 것 자체로
    # 잃는 것은 없으나(상태 파일이 남아 다음 run 이 같은 사실을 다시 본다), **쥔 채 끝나지 않는
    # 감시**는 감시를 영구히 침묵시킨다. 그 둘을 종료 코드로 가르지 않는다.
    _die "다른 감시 run 이 돌고 있다 — 이 창은 보지 않았다(다음 run 이 같은 사실을 다시 본다). ${_PROD_LOCK_ERR}" 2
  fi
  _die "$_PROD_LOCK_ERR" 3
fi
# 임시 상태 파일도 함께 치운다 — `mktemp` 과 `mv` 사이에서 죽으면 그 자리(`/var/lib/...`)에
# 형제 파일이 **영구히 쌓이고** 치우는 자리가 없다(다음 run 은 자기 임시 파일만 본다).
trap '_prod_unlock_all; [ -z "${TMP_STATE:-}" ] || rm -f "$TMP_STATE"' EXIT

NOW_EPOCH="$(date +%s)"

# ── 시각·간격을 systemd 에게 묻는다 ───────────────────────────────────────────
# <systemd 시간 문자열> → 분(정수). 받는 꼴이 아니면 **빈 값**이고 호출자가 그것을 받는다(판정 없이
# 지나가는 길이 없다). `infinity` 도 빈 값이다 — 상한이 없는 unit 의 유예를 무한으로 만들지 않는다
# (매달린 run 이 영영 안 보이는 쪽이 더 비싸다).
_timespan_minutes() {
  local v="$1" us
  [ -n "$v" ] || { printf ''; return 0; }
  case "$v" in infinity) printf ''; return 0 ;; esac
  us="$(systemd-analyze timespan -- "$v" 2>/dev/null | sed -n 's/^[[:space:]]*μs:[[:space:]]*//p' | head -n1)"
  case "$us" in
    '' | *[!0-9]*) printf '' ;;
    *) printf '%s' "$(( us / 60000000 ))" ;;
  esac
}

# **미룸 코드** — 「돌았지만 아무 일도 하지 않았고 다음 run 이 같은 일을 한다」. 정본은 둘 다 이
# 파일 밖에 있다: `4` 는 공유 잠금 술어(`tools/prod-env.sh` 의 `_PROD_LOCK_EXIT`)가 경합에 쓰는
# 코드이고, `5` 는 relay 러너의 `LEASE_BUSY`(runbook §13.2 표 — 「기다리면 풀린다」)다. 깔린 열둘
# 가운데 `5` 를 성공 집합에 둔 것은 relay 뿐이고 다른 갈래의 `5`(`ALREADY_RUNNING`)는 성공 집합
# 밖에서 **운다** — 그래서 전역으로 빼도 per-unit 과 같다(가드가 그 등가를 거동으로 잰다).
DEFER_EXIT_CODES="4 5"
_in_code_set() { case " $2 " in *" $1 "*) return 0 ;; esac; return 1; }
# <unit 이름> → **liveness 집합** = ({0} ∪ `SuccessExitStatus`) − 미룸.
#
# `SuccessExitStatus` 는 실패에서 **빼는** 목록이 아니라 성공에 **더하는** 목록이고, 그 안에는
# 「일은 못 했지만 돌았다」(설계된 무작업 — 개찰 수집·승격·낙찰 수집의 `2`)와 **미룸**이 섞여 있다.
# `0` 만 세면 그 무작업이 **매일의 정상 결말**인 갈래 셋이 건강할 때 STALE 로 운다(영구히 우는 경보는
# 꺼진다). 미룸만 빼면 ⓐ 그 거짓 경보가 없고 ⓑ 「미룸이 사흘 이어짐」은 그대로 선다. 집합을
# **systemd 가 내므로** 이 파일에 unit 별 코드 목록이 없다. 이름 꼴(`SIGTERM`)은 버린다.
_liveness_codes() {
  local code out=" 0 "
  for code in $(systemctl show -P SuccessExitStatus -- "${1}.service" 2>/dev/null || true); do
    case "$code" in '' | *[!0-9]*) continue ;; esac
    if _in_code_set "$code" "$DEFER_EXIT_CODES"; then continue; fi
    out="${out}${code} "
  done
  printf '%s' "$out"
}

# <unit 이름> → 그 타이머의 **최대 연속 간격**(분). 달력 문법은 우리가 해석하지 않는다 —
# `systemd-analyze calendar` 가 낸 발화 시각들의 합집합을 정렬해 이웃 차의 최댓값을 센다. 그래서
# 쉼표 목록(`06,18:00:00`) · 요일 지정 · 시간대가 전부 저절로 맞는다. 못 얻으면 **빈 값**이다.
_timer_max_gap_minutes() {
  local unit="$1" specs spec line cur prev gap out stamps max="" epochs="" spec_max limit=""
  specs="$(systemctl show -p TimersCalendar -- "${unit}.timer" 2>/dev/null \
    | command grep -oE 'OnCalendar=[^;}]*' | sed 's/^OnCalendar=//; s/[[:space:]]*$//')"
  [ -n "$specs" ] || { printf ''; return 0; }
  while IFS= read -r spec; do
    [ -n "$spec" ] || continue
    out="$(systemd-analyze calendar --iterations=4 -- "$spec" 2>/dev/null || true)"
    # `(in UTC):` 줄을 먼저 읽는다 — 그 줄의 시간대가 축어로 `UTC` 라 `date -u -d` 의 해석이 host 의
    # 로캘에 달리지 않는다. **그 줄은 지역 시간이 UTC 와 다를 때만 나온다**(실측) — host 가 UTC 면
    # 없고, 그때는 `Next elapse:`·`Iteration #N:` 줄이 축어로 `UTC` 로 끝난다. 둘 다 읽어야 어느
    # host 에서도 빈손으로 끝나지 않는다(빈손이면 그 갈래가 **영영 UNKNOWN** 이다).
    # **시간대를 우리가 바꾸지 않는다**: 시간대 없는 spec(`*-*-* 06,18:00:00`)은 **지역 시간**으로
    # 해석되므로 `TZ` 를 덮으면 systemd 가 실제로 쓰는 시각과 다른 답을 얻는다.
    stamps="$(printf '%s\n' "$out" | sed -n 's/^[[:space:]]*(in UTC):[[:space:]]*//p')"
    [ -n "$stamps" ] || stamps="$(printf '%s\n' "$out" \
      | sed -n 's/^[[:space:]]*\(Next elapse\|Iteration #[0-9]*\):[[:space:]]*//p')"
    spec_max=""
    while IFS= read -r line; do
      cur="$(date -u -d "$line" +%s 2>/dev/null || true)"
      case "$cur" in '' | *[!0-9]*) continue ;; esac
      epochs="${epochs}${cur}"$'\n'
      if [ -z "$spec_max" ] || [ "$cur" -gt "$spec_max" ]; then spec_max="$cur"; fi
    done < <(printf '%s\n' "$stamps")
    # **합집합의 시간선을 가장 먼저 끝나는 spec 에서 끊는다.** iteration 수가 같아도 주기가 다르면
    # (일일 + 주간) 합집합의 뒤쪽에 「주간 spec 끼리의 이웃」만 남아 최댓값이 참값의 몇 배가 된다 —
    # 문턱이 그만큼 느슨해지는 **fail-open** 이고 감시의 문턱이므로 결과는 침묵이다. 한 spec 안의
    # 쉼표 목록·요일 지정은 iteration 이 참 순서를 내므로 영향이 없다(틀리는 것은 spec 이 여럿일 때다).
    if [ -n "$spec_max" ] && { [ -z "$limit" ] || [ "$spec_max" -lt "$limit" ]; }; then limit="$spec_max"; fi
  done < <(printf '%s\n' "$specs")
  prev=""
  while IFS= read -r cur; do
    [ -n "$cur" ] || continue
    if [ -n "$prev" ]; then
      gap=$(( (cur - prev) / 60 ))
      if [ -z "$max" ] || [ "$gap" -gt "$max" ]; then max="$gap"; fi
    fi
    prev="$cur"
  done < <(printf '%s' "$epochs" | command grep -E '^[0-9]+$' | sort -n -u | awk -v L="$limit" 'L == "" || $1 <= L')
  printf '%s' "${max:-}"
}

# 감시 자신의 간격이 문턱의 셋째 항이다. **감시 타이머가 깔리지 않았으면 0** 이고(그만큼 문턱이
# 좁아진다 — fail-closed), 그 사실은 자기 갈래가 `UNKNOWN` 으로 따로 말한다.
SELF_GAP="$(_timer_max_gap_minutes "$SELF_UNIT")"
[ -n "$SELF_GAP" ] || SELF_GAP=0

# ── 백업 갈래의 파일 사실 — 17J 가 넘긴 축 둘을 함께 본다(runbook §8.7) ─────────
# 이름 꼴 둘은 `tools/prod-backup.sh` 가 정의하고 이 자리가 **그 값을 읽는다**(사본을 두면 꼴을
# 바꾸는 날 감시가 조용히 fail-open 이다). 비어 있으면 그 갈래는 평상이다.
BK_RE_SRC="$REPO_ROOT/tools/prod-backup.sh"
BK_SCHEDULED_RE="$(sed -n "s/^BK_SCHEDULED_RE='\(.*\)'$/\1/p" "$BK_RE_SRC" | head -n1)"
BK_STAGING_RE="$(sed -n "s/^BK_STAGING_RE='\(.*\)'$/\1/p" "$BK_RE_SRC" | head -n1)"
[ -n "$BK_SCHEDULED_RE" ] && [ -n "$BK_STAGING_RE" ] \
  || _die "백업 이름 꼴을 ${BK_RE_SRC} 에서 읽지 못했다 — 꼴이 바뀌었으면 추출을 고친다(판정 없이 지나가지 않는다)" 3

# <정규식> → 보관 디렉터리의 **직계 자식** 가운데 그 꼴인 것의 수.
_bk_count() { ls -1A "$BACKUP_DIR" 2>/dev/null | command grep -cE "$1" || true; }

# → 백업 갈래의 이상 한 줄(없으면 빈 값). `--keep` 는 **unit 의 `ExecStart` 에서 유도**한다.
_backup_axis() {
  local keep sched staging
  sched="$(_bk_count "$BK_SCHEDULED_RE")"
  staging="$(_bk_count "$BK_STAGING_RE")"
  keep="$(systemctl show -P ExecStart -- bidvector-backup.service 2>/dev/null \
    | command grep -oE '[-]-keep[ =][0-9]+' | command grep -oE '[0-9]+' | head -n1)"
  # **못 읽으면 말한다**(fail-closed). 앞 판은 빈 값에서 보관 벌 수 축을 **조용히 껐다** — 그
  # 자리가 지는 사실(「정리를 건너뛴 run 도 0 으로 끝난다」)은 아무도 대신 말하지 않는다. 「재지
  # 못했다」는 「낡았다」가 아니므로 `UNKNOWN:` 접두로 가른다(호출자가 그 접두로 판정을 고른다).
  if [ -z "$keep" ]; then
    printf 'UNKNOWN:보관 벌 수 축을 재지 못했다 — unit 의 ExecStart 에서 --keep 을 읽지 못했다(꼴이 바뀌었으면 추출을 고친다)'
    # 이 축을 못 재는 것과 **staging 자리가 남은 것은 무관하다** — 그 사실을 함께 말하지 않으면
    # 「한 축의 조용한 꺼짐」이 옆 축으로 옮겨간다(갈래는 울지만 자리 수는 사라진다).
    [ "$staging" -gt 0 ] && printf ' · staging 자리 %s 개가 남아 있다(선 run 의 증거)' "$staging"
    return 0
  fi
  if [ "$sched" -gt "$keep" ]; then
    printf '보관 %s 벌 > --keep %s — 보관 정리가 건너뛰어졌다(그 run 은 0 이라 아무것도 울지 않는다)' "$sched" "$keep"
    return 0
  fi
  # staging 자리는 선 run 이 남긴 **증거**다(래퍼가 지우지 않는다 — §8.7 의 「서는 run 이 남긴 자리를
  # 찾는다」가 그것을 읽는다). 그날의 실패는 이미 `OnFailure` 가 울렸으나 **치우지 않은 채 쌓이는 것**은
  # 아무도 말하지 않는다 — 그래서 상태를 올린다. 되풀이는 전이 규칙이 막는다(한 통 뒤 조용하다).
  [ "$staging" -gt 0 ] && printf 'staging 자리 %s 개가 남아 있다(선 run 의 증거 · 끝에서 기다리는 것은 --min-free-mb 거절이다)' "$staging"
  return 0
}

# ── 자료 축(덮인 조회일) — 러너 하나가 지고 이 셸에 SQL 이 0 줄이다 ──────────────
# 계약된 꼴(runbook §9.6): 러너는 갈래마다 한 줄을 찍고 **완결 표식**으로 끝낸다.
#   freshness-report <갈래> coveredThrough=<YYYY-MM-DD|none> verdict=<FRESH|STALE|NEVER_COLLECTED|NOT_JUDGED> notJudged=<사유|none>
#   freshness-report-complete branches=<N>
# 표식의 수와 받은 줄 수가 **같아야** 읽는다 — 끊긴 출력을 「찍힌 갈래는 신선하다」로 읽지 않는다
# (끊김과 완결이 같은 모양이면 침묵이 초록이 된다).
#
# 종료 코드 0 만 읽는다. 그 밖(러너의 비-0 · `docker run` 자신의 125·126·127 · 신호 128+n)은
# **자료 축만** `UNKNOWN` 으로 만든다 — 자료를 못 읽은 것이 「run 이 돌지 않았다」를 가리지 않는다.
#
# **「마지막으로 돈 시각」은 받지 않는다**(17C `CollectionCoverage` 의 사실): 그 값은 덮인 날들
# 가운데 마지막 마침 시각이라 **덮임의 바를 못 넘기는 수집은 돌아도 움직이지 않는다.** 「돌았는가」는
# 이 축이 아니라 축 A(systemd 결과 + 단조 장부)가 진다 — 러너가 그 칸을 찍지 않는 것이 그 오독을
# 구조로 막는 자리다.
DATA_LINES="" DATA_ERR="" DATA_SKIP="" DATA_COMPLETE="" ONEOFF_NAME=""
_data_axis_read() {
  local rc=0
  # **운영 잠금을 잡는 자리는 여기 하나다**(run 의 시작이 아니다 — 그때 잡으면 반입과 겹친 창이 전부
  # 미룸이 되어 **감시가 없는 날**이 된다). 잡은 뒤로는 **종료까지** 쥔다 — 그 뒤에 발송 루프가 오고
  # `curl` 의 `--max-time` 이 15 초이므로 전이가 여럿인 창의 실제 상한은 **갈래 수 × 15 초**(지금
  # 열둘이면 3 분)이고, 바깥 상한은 unit 의 `TimeoutStartSec` 이다. 그 창에 운영자의 `prod-deploy`·
  # `prod-backup` 은 `flock -n` 으로 미룸(4)이 된다 — 공유 술어를 바꾸지 않고 잠금만 먼저 놓을 자리가
  # 없어(해제는 묶음 전체다) 지금은 그 상한을 **적어 둔다**(runbook §9.6 의 알려진 제한). 묶음(프로젝트 + 상태)과 **미룸(4) ↔ 전제 실패(3) 의 갈림**은
  # 공유 술어가 진다(사본 금지 — 형제 래퍼 전부가 그 술어를 쓴다). 반입·주기 러너와 겹치면
  # **건너뛴다** — 울리지 않고 앞 상태를 그대로 둔다(반입 중에 「자료를 못 읽었다」로 우는 것은
  # 되풀이 경보를 가르치는 쪽이다). 축 A 는 이 결과와 무관하게 판정된다.
  if ! _prod_stack_locks "$STATE" "$PROJECT"; then
    if [ "${_PROD_LOCK_EXIT:-3}" = 4 ]; then
      DATA_SKIP="반입·되돌림·주기 러너가 돌고 있어 이번 창의 자료 축은 건너뛴다(앞 상태를 그대로 둔다)"
    else
      DATA_ERR="운영 잠금을 잡지 못했다: ${_PROD_LOCK_ERR}"
    fi
    return 0
  fi
  if ! _prod_release_context "$STATE" "$PROJECT" "$ENVF" "$_PROD_LOCK_PROJECT"; then
    DATA_ERR="release 문맥을 세우지 못했다: ${_PROD_RELEASE_ERR}"
    return 0
  fi
  ONEOFF_NAME="${_PROD_RELEASE_PROJECT}-${ONEOFF_SUFFIX}"
  if ! _prod_oneoff_name_free "$ONEOFF_NAME"; then
    DATA_ERR="$_PROD_ONEOFF_NAME_ERR"
    return 0
  fi
  # 신호로 끝난 run 이 이 컨테이너를 남기면 **다른 래퍼의 잔존 술어가 다음 run 을 세운다** — 감시가
  # 감시를 막는 꼴이다. unit 의 `ExecStopPost` 가 둘째 겹이다(runbook §9.6).
  trap '_watch_on_signal TERM' TERM
  trap '_watch_on_signal INT' INT
  trap '_watch_on_signal HUP' HUP
  set +e
  DATA_LINES="$("${_PROD_RELEASE_COMPOSE[@]}" run --rm -T --no-deps --pull never --name "$ONEOFF_NAME" \
    -e SPRING_MAIN_WEB_APPLICATION_TYPE=none app "$RUNNER_FLAG" 2>/dev/null)"
  rc=$?
  set -e
  trap - TERM INT HUP
  [ "$rc" -eq 0 ] || { DATA_ERR="러너가 ${rc} 로 끝났다(자료 축만 UNKNOWN — 축 A 는 그대로 본다)"; DATA_LINES=""; }
  [ -z "$DATA_ERR" ] || return 0
  _data_completeness
}

# 완결 표식과 **줄 수 등식** — 표식이 말하는 수와 실제로 받은 보고 줄 수가 같아야 읽는다.
_data_completeness() {
  local said got
  said="$(printf '%s\n' "$DATA_LINES" | sed -n 's/^.*freshness-report-complete branches=\([0-9][0-9]*\).*$/\1/p' | head -n1)"
  got="$(printf '%s\n' "$DATA_LINES" | sed -n 's/^.*freshness-report [A-Z_][A-Z_]* coveredThrough=.*$/x/p' | wc -l | tr -d ' ')"
  if [ -z "$said" ]; then
    DATA_ERR="자료 축 보고가 완결 표식 없이 끝났다(받은 줄 ${got} — 끊긴 출력을 초록으로 읽지 않는다)"
  elif [ "$said" != "$got" ]; then
    DATA_ERR="자료 축 보고의 줄 수가 표식과 다르다(표식 ${said} · 받은 줄 ${got})"
  else
    DATA_COMPLETE="$said"
  fi
}

# 덮인 조회일이 **오늘에서 며칠 뒤처졌는가** — 발송 본문의 수 칸에 넣을 **표시용 값**이고 판정이
# 아니다. 판정(`STALE`)은 17C 의 커널이 자기 문턱으로 내린다(여기서 문턱을 다시 세우지 않는다 —
# 세우면 그것이 둘째 문턱이다). 구역은 KST 로 고정한다: 판정 구역이 KST 라 날짜 경계가 같아야 한다.
_lag_days() {
  local covered="$1" then_s now_s
  case "$covered" in
    [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]) ;;
    *) printf '%s' -; return 0 ;;
  esac
  then_s="$(TZ=Asia/Seoul date -d "${covered} 00:00:00" +%s 2>/dev/null)" || { printf '%s' -; return 0; }
  now_s="$(TZ=Asia/Seoul date -d "$(TZ=Asia/Seoul date +%Y-%m-%d) 00:00:00" +%s 2>/dev/null)" || { printf '%s' -; return 0; }
  [ "$now_s" -ge "$then_s" ] || { printf '%s' -; return 0; }
  printf '%s' "$(( (now_s - then_s) / 86400 ))"
}
_watch_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  [ -z "$ONEOFF_NAME" ] || docker rm -f "$ONEOFF_NAME" >/dev/null 2>&1 || true
  echo "run-watch: ${sig} 로 끝났다 — 이 run 의 일회 컨테이너를 치웠다. **쓰기 0** 이고 상태 파일은 앞 run 의 것이 그대로다(다음 run 이 같은 사실을 다시 본다)" >&2
  kill -s "$sig" $$
}

# <갈래 키> <칸 이름> → 러너 줄에서 그 칸의 값. 없으면 빈 값이다. **줄머리를 앵커로 쓰지 않는다** —
# 러너의 출력은 Spring 로거의 접두(시각·수준·클래스)를 달고 나온다. 그 토큰이 보고 줄에만 서는지는
# 완결 표식과 줄 수 등식이 함께 본다.
_data_field() {
  printf '%s\n' "$DATA_LINES" \
    | sed -n "s/^.*freshness-report ${1} .*${2}=\([^ ]*\).*$/\1/p" | head -n1
}

# 상태 넷의 뜻(정본은 runbook §9.6):
#   OK      — 돌았고 받은 것도 문턱 안이다
#   STALE   — **축 A**: 마지막 실행이 문턱보다 오래됐다(또는 백업 파일 축이 말한다)
#   GAP     — **자료 축**: 덮인 조회일이 17C 의 문턱을 넘겼다(「받지 않은 날의 수」가 아니다 —
#             그 수는 저장소에 없다. 덮임은 끊기지 않은 연속 성공 구간의 끝이다)
#   UNKNOWN — 재지 못했다(**사유 열거는 runbook §9.6** — 이 주석에 반쪽을 베껴 두면 그 목록이
#             늘 때마다 낡는다: 이 자리에서 이미 두 번 낡았다. 열거를 남기려면 runbook 과 같은
#             집합임을 재는 등식이 함께 있어야 한다)
#
# ── 상태 파일 — 「앞서 무엇을 보냈는가」와 갈래별 마지막 실행의 장부 ─────────────
# 꼴은 줄 단위이고 **엄격하다**: 모르는 줄이 하나라도 있으면 파일 전체를 **손상**으로 보고 모든 갈래가
# `UNKNOWN` 이 된다(손으로 고쳐 조용해지는 길을 두지 않는다 — 무엇을 잃었는지 알 수 없다).
#
# **부재는 손상이 아니다.** 첫 run 에는 장부가 없고, 그때 할 일은 「모른다」가 아니라 **systemd 가 아는
# 것만으로 판정하고 장부를 세우는 것**이다. 부재를 손상으로 보면 **첫 run 이 모든 갈래를 울리고**
# 그 뒤 두 번째 run 에서야 참말을 하게 된다(가드가 이 모순을 잡았다). 「지우면 조용해진다」는 이 가름
# 에서도 성립하지 않는다 — 지운 뒤의 판정은 마지막 run 의 결말에서 서고, 그 결말이 미룸이면
# `last_success` 가 비어 **UNKNOWN 으로 울며**, 성공이어도 그 시각이 문턱을 넘겼으면 **STALE 로 운다.**
# 조용해지는 경우는 「그 갈래가 방금 성공했다」일 때뿐이고 그것은 참말이다.
STATE_FILE="$STATE/$STATE_FILE_NAME"
STATE_CORRUPT="" PREV_STATE="" PREV_SUCCESS="" PREV_GAP=""
# **손상이면 앞의 값을 하나도 쓰지 않는다.** 손상 줄 **앞**까지 파싱된 값만 남기면 갈래마다 임의로
# 다른 처우가 된다(먼저 적힌 갈래는 장부를 이어받고 뒤에 적힌 갈래는 못 받는다) — 「파일 전체를
# 손상으로 본다」는 문면이 그 자리에서 깨진다.
_state_forget() { PREV_STATE="" PREV_SUCCESS="" PREV_GAP=""; }
_state_load() {
  local line rest key n=0
  [ -e "$STATE_FILE" ] || return 0
  [ -r "$STATE_FILE" ] || { STATE_CORRUPT="읽지 못했다"; _state_forget; return 0; }
  while IFS= read -r line || [ -n "$line" ]; do
    n=$((n + 1))
    if [ "$n" -eq 1 ]; then
      [ "$line" = "# bidvector run-watch state v${STATE_FILE_VERSION}" ] \
        || { STATE_CORRUPT="머리말이 v${STATE_FILE_VERSION} 가 아니다"; _state_forget; return 0; }
      continue
    fi
    case "$line" in
      'watchedAt '*) continue ;;
      'branch '*)
        rest="${line#branch }"
        if [[ "$rest" =~ ^([A-Za-z0-9@:._-]+)\ (OK|STALE|GAP|UNKNOWN)\ (-|[0-9]+)\ (-|[0-9]+)$ ]]; then
          key="${BASH_REMATCH[1]}"
          PREV_STATE="${PREV_STATE}${key}=${BASH_REMATCH[2]}"$'\n'
          PREV_SUCCESS="${PREV_SUCCESS}${key}=${BASH_REMATCH[3]}"$'\n'
          PREV_GAP="${PREV_GAP}${key}=${BASH_REMATCH[4]}"$'\n'
        else
          STATE_CORRUPT="branch 줄의 꼴이 아니다"
          _state_forget; return 0
        fi
        continue ;;
      *) STATE_CORRUPT="모르는 줄이 있다"; _state_forget; return 0 ;;
    esac
  done < "$STATE_FILE"
}
# 키를 **정확히** 맞춘다 — `sed` 패턴에 넣으면 unit 이름의 `.` 가 아무 글자나 받아 **남의 갈래 값**을
# 읽을 수 있다(`bidvector-a.b` ↔ `bidvector-axb`). 이름은 패턴이 아니라 문자열로 비교한다.
_prev_of() { printf '%s' "$1" | awk -F= -v k="$2" '$1 == k { print $2; exit }'; }

_state_load

# ── 감시 대상 ─────────────────────────────────────────────────────────────────
WANT_UNITS="$(sed -n '/^[[:space:]]*#/d; /^[[:space:]]*$/d; s/[[:space:]]*$//; p' "$UNITS_FILE" | sort -u)"
[ -n "$WANT_UNITS" ] || _die "감시 대상 등재본이 비어 있다: ${UNITS_FILE}" 3
HAVE_UNITS="$(systemctl list-unit-files --no-legend --no-pager 'bidvector-*.timer' 2>/dev/null \
  | awk '{print $1}' | sed 's/\.timer$//' | sort -u || true)"
ALL_UNITS="$(printf '%s\n%s\n' "$WANT_UNITS" "$HAVE_UNITS" \
  | command grep -E '^bidvector-[A-Za-z0-9@:._-]+$' | sort -u)"
EXTRA_UNITS="$(comm -13 <(printf '%s\n' "$WANT_UNITS") <(printf '%s\n' "$HAVE_UNITS" | command grep -E '^bidvector-' || true) || true)"

_data_axis_read

N_OK=0 N_STALE=0 N_GAP=0 N_UNKNOWN=0 N_SENT=0 N_TOTAL=0 SEND_FAILED=0
NEW_STATE_LINES=""

for unit in $ALL_UNITS; do
  N_TOTAL=$((N_TOTAL + 1))
  verdict="" reason="" last_success="" gap_days="-" threshold="" grace="" live_codes="" send_failed_here=0 ledger_future=""
  timer_load="$(systemctl show -P LoadState -- "${unit}.timer" 2>/dev/null || true)"
  svc_load="$(systemctl show -P LoadState -- "${unit}.service" 2>/dev/null || true)"
  if [ "$timer_load" != loaded ] || [ "$svc_load" != loaded ]; then
    verdict=UNKNOWN
    reason="깔리지 않았다(타이머 ${timer_load:-?} · service ${svc_load:-?}) — 깔리지 않은 갈래는 영영 돌지 않는다"
  else
    unit_gap="$(_timer_max_gap_minutes "$unit")"
    tss="$(_timespan_minutes "$(systemctl show -P TimeoutStartUSec -- "${unit}.service" 2>/dev/null || true)")"
    if [ -z "$unit_gap" ]; then
      verdict=UNKNOWN
      reason="타이머의 발화 간격을 재지 못했다(OnCalendar 꼴을 받지 못했다) — 문턱을 유도할 수 없다"
    else
      threshold=$(( unit_gap * 2 + ${tss:-0} + SELF_GAP ))
      exit_status="$(systemctl show -P ExecMainStatus -- "${unit}.service" 2>/dev/null || true)"
      active_state="$(systemctl show -P ActiveState -- "${unit}.service" 2>/dev/null || true)"
      exit_ts="$(systemctl show --timestamp=unix -P ExecMainExitTimestamp -- "${unit}.service" 2>/dev/null || true)"
      start_ts="$(systemctl show --timestamp=unix -P ExecMainStartTimestamp -- "${unit}.service" 2>/dev/null || true)"
      exit_ts="${exit_ts#@}"; start_ts="${start_ts#@}"
      case "$exit_ts" in '' | *[!0-9]*) exit_ts="" ;; esac
      case "$start_ts" in '' | *[!0-9]*) start_ts="" ;; esac
      # **미래 시각은 결말도 시작도 아니다.** 꼴 검사만 지나면 앞으로 튄 시계에서 끝난 run 의
      # 마침 시각이 장부에 박히고, 다음 창은 그 장부를 미래로 보아 `UNKNOWN` 으로 울고 장부를
      # 비운다 — 그 다음 창은 다시 `OK`(회복)다. 주기 2 로 **창마다 한 통**이 가는 진동이고,
      # 되풀이 경보를 막는 것이 이 감시의 설계 전제다. 받지 않으면 두 창이 같은 판정이라 전이가
      # 없어 한 통으로 끝난다. 미래의 `start_ts` 가 `activating` 유예를 늘 참으로 만드는 자리도
      # 같이 닫힌다.
      [ -z "$exit_ts" ] || [ "$exit_ts" -le "$NOW_EPOCH" ] || exit_ts=""
      [ -z "$start_ts" ] || [ "$start_ts" -le "$NOW_EPOCH" ] || start_ts=""

      # **장부를 먼저 갱신한다** — 재는 것은 「일을 했는가」가 아니라 **「타이머가 떠서 run 이
      # 끝났는가」**(liveness)다. 그 집합은 깔린 문면에서 유도한다(`_liveness_codes`) — 미룸만 빼므로
      # 설계된 무작업(`2`)은 장부를 전진시키고 미룸(`4`·relay 의 `5`)은 전진시키지 않는다. 단조다
      # (뒤로 가지 않는다). systemd 가 실패로 보는 코드는 §9.5 의 `OnFailure` 가 이미 운다.
      last_success="$(_prev_of "$PREV_SUCCESS" "$unit")"
      case "$last_success" in '' | '-' | *[!0-9]*) last_success="" ;; esac
      # **미래 시각은 장부가 아니다.** 장부가 단조라 앞으로 튄 시계에서 끝난 run 하나가 값을 미래에
      # 고정하면, 나이가 음수가 되어 문턱을 **영영 넘지 않고** 그 갈래가 침묵한다(이 host 류의 WSL2
      # 에서 시계가 튄다). 그 값은 버리고 이 창은 `UNKNOWN` 으로 운다 — 다음 run 이 systemd 의
      # 결말에서 다시 세운다(fail-closed · 자기 치유).
      ledger_future=""
      if [ -n "$last_success" ] && [ "$last_success" -gt "$NOW_EPOCH" ]; then
        ledger_future="$last_success"; last_success=""
      fi
      live_codes="$(_liveness_codes "$unit")"
      if [ -n "$exit_ts" ] && _in_code_set "${exit_status:-x}" "$live_codes"; then
        if [ -z "$last_success" ] || [ "$exit_ts" -gt "$last_success" ]; then last_success="$exit_ts"; fi
      fi

      if [ -n "$STATE_CORRUPT" ]; then
        verdict=UNKNOWN
        reason="상태 장부가 손상됐다(${STATE_CORRUPT}) — 무엇을 잃었는지 알 수 없다(이 run 이 장부를 다시 세운다)"
      elif [ -n "$ledger_future" ]; then
        verdict=UNKNOWN
        reason="장부의 마지막 실행이 **미래**다($(TZ=Asia/Seoul date -d "@${ledger_future}" '+%Y-%m-%dT%H:%M:%S%z' 2>/dev/null || echo "${ledger_future}")) — 앞으로 튄 시계가 남긴 값이라 이 run 이 그 값을 버린다(다음 run 이 systemd 의 결말에서 다시 세운다)"
        last_success=""
      elif [ "$active_state" = activating ]; then
        # 도는 중인 긴 run 을 미실행으로 읽지 않는다. 유예는 `시작 + 상한`이고, 상한이 없는 unit
        # (`infinity`)에서는 **그 unit 의 주기**를 쓴다 — 제 주기를 넘겨 매달린 run 은 늦은 것이다.
        grace="${tss:-$unit_gap}"
        if [ -n "$start_ts" ] && [ "$NOW_EPOCH" -le $(( start_ts + grace * 60 )) ]; then
          verdict=OK; reason="도는 중이다(시작 뒤 유예 ${grace}분 안)"
        else
          verdict=STALE; reason="도는 중인데 유예 ${grace}분을 넘겼다"
        fi
      elif [ -z "$last_success" ]; then
        verdict=UNKNOWN
        reason="마지막 실행을 모른다(장부에 없고 마지막 run 도 0 이 아니다 — 미룸이 이어지면 이 자리다)"
      elif [ $(( (NOW_EPOCH - last_success) / 60 )) -gt "$threshold" ]; then
        verdict=STALE
        reason="마지막 실행이 $(( (NOW_EPOCH - last_success) / 60 ))분 전이고 문턱 ${threshold}분을 넘겼다"
      else
        verdict=OK; reason="마지막 실행이 문턱 ${threshold}분 안이다"
      fi
    fi
  fi

  # ── 자료 축 — 축 A 를 가리지 않고 **따로** 본다 ─────────────────────────────
  data_branch=""
  case "$unit" in
    bidvector-collection) data_branch=NOTICE_LIST ;;
    bidvector-opening-collection) data_branch=OPENING_RESULT_LIST ;;
    # **낙찰 수집에는 자료 축이 없다** — 17C 의 `CollectionBranch` 는 둘이고(공고 목록 · 개찰 결과
    # 목록) 그것이 「사용자 화면의 사실」의 전수다. 없는 갈래를 여기 적으면 러너가 그 줄을 찍지
    # 못해 **매 창 「자료 축의 줄을 받지 못했다」로 UNKNOWN** 이 되고, 그 거짓 경보가 되풀이된다.
    # 그 갈래의 미실행은 축 A 가 혼자 진다.
  esac
  if [ -n "$data_branch" ] && [ -z "$DATA_SKIP" ]; then
    if [ -n "$DATA_ERR" ]; then
      verdict=UNKNOWN; reason="${reason} · 자료 축을 읽지 못했다(${DATA_ERR})"
    else
      dv="$(_data_field "$data_branch" verdict)"
      dc="$(_data_field "$data_branch" coveredThrough)"
      case "$dv" in FRESH | STALE | NEVER_COLLECTED | NOT_JUDGED) ;; *) dv="" ;; esac
      if [ -z "$dv" ]; then
        verdict=UNKNOWN; reason="${reason} · 자료 축의 줄을 받지 못했다(${data_branch})"
      else
        # **자료 축은 「받은 것」을 말하고 축 A 는 「돌았는가」를 말한다.** 축 A 가 이미 나쁘면
        # (`STALE`·`UNKNOWN`) 자료 축이 그것을 내리지 않는다 — 「돌지 않았다」가 「받은 것이
        # 낡았다」보다 큰 사실이다. `case` 가 그 순서를 든다.
        case "$dv" in
          FRESH)
            # 판정은 보태지 않고 **수만 세운다** — 회복 경보의 `--gap-days` 가 이 자리에서 오지
            # 않으면 늘 `unknown` 이고, 발송기 fixture 는 「회복은 수를 갖는다」를 전제한다.
            gap_days="$(_lag_days "$dc")"
            ;;
          NOT_JUDGED)
            # 17C 가 이 갈래를 **날짜로 재지 않는다**(성숙 지연 캠페인 — 덮인 조회일이 구조적으로
            # 과거다). 그러니 이 축은 아무 판정도 보태지 않고, 그 갈래의 미실행은 **축 A 가 혼자**
            # 진다. 두 층의 분담을 문면으로 남긴다(runbook §9.6).
            reason="${reason} · 자료 축은 이 갈래를 날짜로 재지 않는다(성숙 지연 캠페인 · 미실행은 이 unit 축이 진다)"
            ;;
          NEVER_COLLECTED)
            verdict=UNKNOWN; reason="${reason} · 그 갈래의 성공 수집이 아직 없다"
            ;;
          STALE)
            # 수는 **표시용**이고 판정은 17C 의 것이다. 문면은 받은 사실만 말한다 — 「전 업종을
            # 받았다」를 함의하지 않는다(덮임의 바는 슬롯 **계수**이고 업종 집합이 아니다 ·
            # `OPEN-17C-COVERAGE-SLOT-COUNT-NOT-SET`).
            gap_days="$(_lag_days "$dc")"
            case "$verdict" in
              OK) verdict=GAP
                  reason="${reason} · 덮인 조회일이 ${dc:-unknown} 까지다(17C 의 문턱을 넘겼다 — 그 뒤의 날은 받지 않았거나 반쪽이다 · 메우기는 사람이고 §14.7)" ;;
              *) reason="${reason} · 자료 축도 낡음을 말한다(덮인 조회일 ${dc:-unknown})" ;;
            esac
            ;;
        esac
      fi
    fi
  elif [ -n "$data_branch" ]; then
    # 건너뛴 창에서는 **앞의 공백 값과 앞의 판정을 그대로 들고 간다**(지어내지 않는다).
    gap_days="$(_prev_of "$PREV_GAP" "$unit")"
    case "$gap_days" in '' | *[!0-9-]*) gap_days="-" ;; esac
    # **재지 않은 축으로 회복을 알리지 않는다**(가드가 이 결함을 잡았다): 앞 창이 `GAP` 이었는데 이
    # 창에서 자료 축을 건너뛰면, 축 A 만 보고 `OK` 로 내려가 **「회복됐다」한 통**이 간다. 공백이
    # 메워졌는지는 **아무도 보지 않았다.** 그래서 앞의 `GAP` 을 그대로 들고 간다 — 축 A 가 나빠지면
    # 그쪽이 이긴다(아래 `case` 가 그 순서다).
    if [ "$(_prev_of "$PREV_STATE" "$unit")" = GAP ]; then
      case "$verdict" in
        OK) verdict=GAP; reason="${reason} · 앞 창의 자료 축 판정을 그대로 들고 간다(이 창에서는 재지 않았다)" ;;
      esac
    fi
    reason="${reason} · ${DATA_SKIP}"
  fi

  if [ "$unit" = bidvector-backup ]; then
    bk="$(_backup_axis)"
    # 자료 축과 **같은 규율**이다 — 축 A 가 이미 나쁘면 파일 축이 그것을 내리지 않는다.
    # `UNKNOWN`(깔리지 않았다)을 `STALE` 로 덮으면 「돌지 않는다」가 「파일이 낡았다」로 가려진다.
    # 그리고 **「재지 못했다」와 「낡았다」를 가른다**(`UNKNOWN:` 접두 — verifier L-3).
    case "$bk" in
      '') ;;
      UNKNOWN:*)
        case "$verdict" in
          OK) verdict=UNKNOWN; reason="${reason} · ${bk#UNKNOWN:}" ;;
          *) reason="${reason} · ${bk#UNKNOWN:}" ;;
        esac ;;
      *)
        case "$verdict" in
          OK) verdict=STALE; reason="${reason} · ${bk}" ;;
          *) reason="${reason} · ${bk}" ;;
        esac ;;
    esac
  fi

  case "$verdict" in
    OK) N_OK=$((N_OK + 1)) ;;
    STALE) N_STALE=$((N_STALE + 1)) ;;
    GAP) N_GAP=$((N_GAP + 1)) ;;
    *) N_UNKNOWN=$((N_UNKNOWN + 1)) ;;
  esac

  if [ -n "$last_success" ]; then
    last_iso="$(TZ=Asia/Seoul date -d "@${last_success}" '+%Y-%m-%dT%H:%M:%S%z' 2>/dev/null || echo unknown)"
  else
    last_iso=unknown
  fi
  gap_out=unknown
  [ "$gap_days" = - ] || gap_out="$gap_days"
  echo "run-watch: ${unit} ${verdict} 마지막실행=${last_iso} 문턱=${threshold:-unknown}분 뒤처짐=${gap_out} — ${reason}"

  prev="$(_prev_of "$PREV_STATE" "$unit")"
  [ -n "$prev" ] || prev=미평가
  # **상태가 바뀔 때만 운다.** 첫 평가(장부에 없음)에서 비정상이면 한 통 보낸다 — 「지우면
  # 조용해진다」가 성립하지 않는 쪽이다. 첫 평가가 `OK` 면 보내지 않는다.
  if [ "$verdict" != "$prev" ] && { [ "$verdict" != OK ] || [ "$prev" != 미평가 ]; }; then
    kind=--missed-run
    [ "$verdict" != OK ] || kind=--recovered
    if [ -n "$DRY" ]; then
      echo "run-watch: 보내지 않았다(--dry-run) ${unit} ${prev} → ${verdict}"
    else
      send_rc=0
      "$ALERT_SCRIPT" "$kind" "$unit" --last-success "$last_iso" --gap-days "$gap_out" \
        --env-file "$RELAY_ENVF" >/dev/null 2>&1 || send_rc=$?
      if [ "$send_rc" -eq 0 ]; then
        N_SENT=$((N_SENT + 1))
        echo "run-watch: 보냈다 ${unit} ${prev} → ${verdict}"
      else
        SEND_FAILED=$((SEND_FAILED + 1))
        send_failed_here=1
        echo "run-watch: 보내지 못했다 ${unit} ${prev} → ${verdict} — 발송기 종료 ${send_rc}(자격·통로는 runbook §13.2)" >&2
      fi
    fi
  fi
  # **발송에 실패한 갈래는 앞 판정을 장부에 남긴다.** 새 판정을 쓰면 다음 창에 `prev == verdict` 라
  # 전이가 없고 발송기를 다시 부르지 않는다 — 한 번의 `429`·`5xx`·일시적 DNS 실패가 그 갈래의
  # 미실행 경보를 **영구히 삼킨다**(멈춘 갈래는 상태가 더 바뀌지 않는다). 앞 판정이 없던 첫
  # 평가였으면 줄을 **쓰지 않는다** — 부재는 손상이 아니라 첫 평가이므로 다음 run 이 같은 전이를
  # 다시 보고 다시 보낸다. 되풀이 상한은 타이머가 하루 두 번인 것으로 이미 서 있다. 마지막 실행·공백
  # 칸은 **이 창의 값**을 그대로 쓴다(장부의 단조성은 발송 결과와 무관하다).
  state_verdict="$verdict"
  [ "$send_failed_here" = 0 ] || state_verdict="$prev"
  # **계획만 보는 run 도 전이를 소비하지 않는다.** runbook 의 「거는 법 — 손 실행」이 `--dry-run` 을
  # 권하는데, 그 run 이 장부를 전진시키면 다음 타이머 창에 전이가 없어 **그 경보가 영구히 사라진다**
  # (운영자가 손으로 한 번 들여다본 대가가 경보 하나다). 발송 실패와 같은 규율이다.
  [ -z "$DRY" ] || state_verdict="$prev"
  case "$state_verdict" in
    OK | STALE | GAP | UNKNOWN)
      NEW_STATE_LINES="${NEW_STATE_LINES}branch ${unit} ${state_verdict} ${last_success:--} ${gap_days}"$'\n' ;;
  esac
done

if [ -n "$EXTRA_UNITS" ]; then
  echo "run-watch: 등재본에 없는 타이머가 깔려 있다 — $(printf '%s' "$EXTRA_UNITS" | tr '\n' ' ')(감시는 했다 · ${UNITS_FILE} 와 runbook 을 함께 고친다)" >&2
fi

# ── 상태 파일을 원자적으로 바꿔 쓴다 ─────────────────────────────────────────
# 같은 디렉터리의 임시 파일 + `mv` — 반쯤 쓰인 파일이 남지 않는다(다음 run 이 그것을 손상으로 보고
# 되풀이 경보를 내는 길을 없앤다).
TMP_STATE="$(mktemp "${STATE_FILE}.XXXXXX")" || _die "상태 파일의 임시 자리를 만들지 못했다: ${STATE_FILE}" 5
chmod 0600 "$TMP_STATE" || _die "상태 파일의 권한을 세우지 못했다: ${TMP_STATE}" 5
{
  printf '# bidvector run-watch state v%s\n' "$STATE_FILE_VERSION"
  printf 'watchedAt %s\n' "$NOW_EPOCH"
  printf '%s' "$NEW_STATE_LINES"
} > "$TMP_STATE" || _die "상태 파일을 쓰지 못했다: ${TMP_STATE}" 5
mv -f "$TMP_STATE" "$STATE_FILE" || _die "상태 파일을 바꿔 쓰지 못했다: ${STATE_FILE}" 5

echo "run-watch: 평가 ${N_TOTAL} · OK ${N_OK} · STALE ${N_STALE} · GAP ${N_GAP} · UNKNOWN ${N_UNKNOWN} · 보냄 ${N_SENT} · 감시간격 ${SELF_GAP}분${DATA_SKIP:+ · 자료 축 건너뜀}"
[ "$SEND_FAILED" -eq 0 ] || _die "경보를 보내지 못한 갈래가 ${SEND_FAILED} 개다 — 통로가 죽은 것은 조용할 수 없다(journal 이 정본이다)" 4
exit 0

#!/usr/bin/env bash
# M17/17M — **host 밖에서** 공개 신선도 투영을 읽고 판정한다(계약 D-5·D-8).
#
#     ./tools/pulse-check.sh --origin <https://도메인> [--retry-delay-seconds <N>]
#
# 운영 host 가 꺼져 있는 동안 그것을 아는 길은 밖에서 읽는 것뿐이다 — host 는 밖으로 쏘지 않고,
# host 안의 감시(runbook §9.4~§9.6)는 host 와 함께 멈춘다. 이 스크립트가 그 밖의 자리다.
#
# **종료 코드가 곧 처방이다** — 운영자가 할 일이 다르기 때문에 사유마다 코드를 가른다.
#   0 조용(전 갈래 FRESH 또는 NOT_JUDGED)
#   3 설정 부재·사용법(변수가 없다 — **건너뛰지 않는다**. 조용한 건너뜀은 감시의 부재다)
#   4 **도달 불가**: 연결·TLS 실패, 200 이 아닌 응답(429 를 뺀다) → 서비스가 없다(반입·재기동)
#   5 **계약 어긋남**: 응답 꼴이 공개 계약과 다르다 → 판(release)과 감시자가 어긋났다
#   6 **낡음**: STALE 또는 NEVER_COLLECTED 갈래 ≥ 1 → 서비스는 있고 자료가 낡았다(수집 확인)
#   7 **이어지는 429**: 상한에 계속 걸린다 → 도달은 되지만 신선도 축이 무기한 미지다
#
# 4 와 6 을 가르는 것이 이 스크립트의 핵심이다. 둘을 접으면 「서비스가 내려갔다」와 「수집이
# 멈췄다」가 같은 통지가 되고, 운영자가 둘 중 어느 처방을 꺼낼지 모른다.
#
# **429 는 도달 실패가 아니다.** 한 번은 조용히 한 번 더 시도하고, 두 번째도 429 면 운다 — 그
# 상태가 신선도 감시를 **조용히 끄는** 유일한 길이라서다(상한은 호출자 주소별이므로 남이 밖의
# 감시자의 버킷을 태우려면 같은 주소여야 한다). 알려진 제한은 runbook §9.7 에 있다.
#
# **필수 갈래가 각각 정확히 한 번 있어야 한다**(Codex r1 ②). 앞 판은 「갈래 수 > 0」만 봤고, 그래서
# `NOTICE_LIST` 가 응답에서 **통째로 사라진** 판을 통과시켰다 — 남은 갈래가 조용하면 전체가 조용하다.
# 필요한 이름의 열거는 이 스크립트에 적지 않고 **등재본**(`config/quality/public-freshness-branches.txt`)
# 에서 읽는다. 그 등재본과 `CollectionBranch`·OpenAPI enum 의 등식은 계약 test 가 잰다.
#
# **문턱을 여기서 재지 않는다.** 날짜도 시각도 받지 않고 판정만 받는다 — 문턱을 host 가 쥐므로
# 밖에 그 사본이 서지 않고, 이 스크립트의 주기를 늘려도 문턱이 느슨해지지 않는다.
set -euo pipefail

# **마지막 줄은 `pulse-check: [표지] 사유` 다.** 표지가 있는 사유: 계약 위반 사유가 **전부 코드 5**
# 라서, 종료 코드 등식만으로는 「맞는 코드, **틀린 사유**」를 가를 수 없다(verifier r1 H1 — 「어휘 밖
# 판정」 fixture 가 사실은 「JSON 아님」 자리에서 끊겼고 그 경우가 공허했다). 표지는 **가드가 경우마다
# 단언하는 값**이고, 코드는 runbook §9.7 의 처방을 가르는 값이다 — 둘은 다른 일을 한다.
#
# 표지는 **이 스크립트가 정한 고정 문자열**이다(응답에서 온 값이 아니다 — ⑥ 의 「계약 밖 값을 싣지
# 않는다」와 어긋나지 않는다).
_say() { echo "pulse-check: [$1] $2"; }
_die() { echo "pulse-check: [$1] $2" >&2; exit "${3:-1}"; }

readonly PATH_SUFFIX="/api/public/data-freshness"
# 등재본 자리 — **자기 위치 기준 한 자리**다(호출자의 작업 디렉터리에 기대지 않는다). 앞 판은
# 작업 디렉터리 기준 되돌아보기를 하나 더 뒀는데, 그 분기가 필요했던 유일한 이유는 가드가 변이
# 사본을 임시 디렉터리에 두었기 때문이다 — 가드가 사본을 `tools/` 아래에 두고 `config/` 를 그 옆에
# 복사하도록 바꾸면서 지웠다(code review r2 LOW-7: 허용 목록 성격의 파일을 cwd 에서 찾는 분기를
# production 스크립트에 두지 않는다). 없으면 **실패다**(exit 3): 등재본 없이 도는 판정은 갈래 집합
# 축이 빠진 판정이다.
readonly BRANCH_REGISTRY_RELATIVE="config/quality/public-freshness-branches.txt"
readonly BRANCH_REGISTRY="$(cd "$(dirname "$0")/.." && pwd)/$BRANCH_REGISTRY_RELATIVE"
readonly FETCH_TIMEOUT_S=15
readonly DEFAULT_RETRY_DELAY_S=20
# 판정 어휘 — **닫혀 있다.** 여기 없는 값은 계약 어긋남이다(판과 감시자가 어긋난 상태이고,
# 모르는 값을 조용히 지나면 그 어긋남이 신선도 감시를 소리 없이 비운다).
readonly QUIET_VERDICTS="FRESH NOT_JUDGED"
readonly ALARM_VERDICTS="STALE NEVER_COLLECTED"

origin="" retry_delay="$DEFAULT_RETRY_DELAY_S"
while [ "$#" -gt 0 ]; do
  case "$1" in
    --origin) [ "$#" -ge 2 ] || _die ARG_MISSING_VALUE "--origin 값이 없다" 3; origin="$2"; shift 2 ;;
    --retry-delay-seconds)
      [ "$#" -ge 2 ] || _die ARG_MISSING_VALUE "--retry-delay-seconds 값이 없다" 3; retry_delay="$2"; shift 2 ;;
    *) _die ARG_UNKNOWN "알 수 없는 인자: $1" 3 ;;
  esac
done

# 변수 부재는 **실패다.** 워크플로가 이 자리에서 건너뛰면 감시가 없는 것과 같은 값이 되고,
# 그 상태는 초록으로 보인다.
[ -n "$origin" ] \
  || _die ORIGIN_EMPTY "--origin 이 비었다 — 저장소 변수(BIDVECTOR_PUBLIC_ORIGIN)가 설정되지 않았다" 3
# **https 를 요구한다.** 공개 자료라 비밀은 아니지만, 평문이면 중간에서 FRESH 를 위조해 경보를
# 끌 수 있다 — 감시의 값은 「위조되지 않은 판정」에 달려 있다.
case "$origin" in
  https://*) ;;
  *) _die ORIGIN_NOT_HTTPS "--origin 은 https:// 로 시작해야 한다 — 평문이면 판정을 위조해 경보를 끌 수 있다" 3 ;;
esac
[[ "$retry_delay" =~ ^[0-9]+$ ]] || _die RETRY_DELAY_NOT_INT "--retry-delay-seconds 는 정수다" 3
command -v curl >/dev/null 2>&1 || _die NEED_CURL "curl 이 필요하다" 3
command -v jq >/dev/null 2>&1 || _die NEED_JQ "jq 가 필요하다" 3
[ -f "$BRANCH_REGISTRY" ] \
  || _die REGISTRY_MISSING "필수 갈래 등재본이 없다: ${BRANCH_REGISTRY_RELATIVE}" 3
# 주석·빈 줄을 뺀 이름들. **비어 있으면 실패다** — 빈 등재본은 아래 집합 등식을 공허하게 만든다.
# `|| true` 가 **필요하다**: `grep -v` 는 남는 줄이 없으면 종료 1 이고 `pipefail` 아래에서 이
# 대입이 스크립트를 **문면 없이** 죽인다 — 그러면 바로 아래 `REGISTRY_EMPTY` 는 닿을 수 없는 분기가
# 된다(실측: 빈 등재본에서 rc=1 · 출력 0 줄. 가드에 그 경우가 없어 보이지 않았다). 삼키는 것이
# 아니다: 비어 있음은 **다음 줄이 명시적으로** 거절한다.
REQUIRED_BRANCHES="$(command grep -vE '^[[:space:]]*(#|$)' "$BRANCH_REGISTRY" | tr -d ' \t' || true)"
readonly REQUIRED_BRANCHES
[ -n "$REQUIRED_BRANCHES" ] \
  || _die REGISTRY_EMPTY "필수 갈래 등재본이 비었다 — 빈 목록은 집합 등식을 공허하게 만든다" 3

readonly URL="${origin%/}${PATH_SUFFIX}"

# 본문과 상태 코드를 한 번에 받는다. `--fail` 을 쓰지 않는다 — 비-200 의 **코드가 처방을 가르므로**
# 코드를 봐야 한다. `-L` 도 쓰지 않는다: 평문으로의 redirect 를 따라가면 위의 https 요구가 무의미해진다.
# `--proto '=https'` 로 첫 요청의 규약도 고정한다.
BODY="" STATUS=""
CURL_DIAG="$(mktemp)"
trap 'rm -f "$CURL_DIAG"' EXIT
_diag() { tail -n 1 "$CURL_DIAG" 2>/dev/null | tr -d '\r'; }
_fetch() {
  local out rc
  set +e
  # 진단을 **버리지 않는다**: `--show-error` 의 출력을 파일로 받아 마지막 줄만 사유에 싣는다.
  # 그 줄은 curl 자신의 문면(호스트 이름까지)이고 **응답 내용이 아니다** — ⑥ 이 막는 것은 계약 밖
  # 응답의 값이다. 주소는 D-7 에서 공개 값이다(DNS·CT 로 보인다).
  out="$(curl --silent --show-error --proto '=https' --max-time "$FETCH_TIMEOUT_S" \
    --header 'Accept: application/json' --write-out '\n%{http_code}' "$URL" 2>"$CURL_DIAG")"
  rc=$?
  set -e
  [ "$rc" -eq 0 ] || return "$rc"
  STATUS="${out##*$'\n'}"
  BODY="${out%$'\n'*}"
}

if ! _fetch; then
  _die UNREACHABLE "도달 불가 — 서비스가 없다(반입·재기동을 본다): $(_diag)" 4
fi

if [ "$STATUS" = "429" ]; then
  _say THROTTLED_RETRY "429 — 도달은 됐다(상한). ${retry_delay}초 뒤 한 번 더 본다"
  sleep "$retry_delay"
  if ! _fetch; then
    _die UNREACHABLE_RETRY "도달 불가 — 재시도도 섰다: $(_diag)" 4
  fi
  [ "$STATUS" != "429" ] \
    || _die THROTTLED "429 가 이어진다 — 도달은 되지만 신선도 축이 미지다(runbook §9.7 의 알려진 제한)" 7
fi

[ "$STATUS" = "200" ] \
  || _die STATUS_NOT_200 "도달 불가 — 200 이 아니다(${STATUS}). 서비스가 없거나 경로가 바뀌었다" 4

jq -e 'type == "object"' >/dev/null 2>&1 <<<"$BODY" \
  || _die BODY_NOT_OBJECT "계약 어긋남 — 응답이 JSON 객체가 아니다" 5

# 꼴 술어 넷. **열거가 아니라 등식**이다 — 「있어야 하는 칸이 있다」가 아니라 「칸이 정확히
# 이것뿐이다」를 요구해야 칸이 늘어난 판을 잡는다(늘어난 칸은 동의 밖의 공개다).
# **계약 밖 값을 로그에 싣지 않는다**(Codex r1 ⑥) — 꼴이 깨진 응답의 키·판정 원문을 찍으면 그
# 내용이 Actions 로그에 남는다(그 로그는 저장소 주인 밖에서도 보일 수 있고, 깨진 응답의 내용은
# 우리가 정한 것이 아니다). 그래서 **고정된 사유와 계수·타입만** 낸다 — 어느 축이 어긋났는지는
# 사유 문장이 가르고, 내용은 host 쪽 로그에서 본다.
top_keys_n="$(jq -r 'keys | length' <<<"$BODY")"
top_is_branches_only="$(jq -r '(keys == ["branches"]) | tostring' <<<"$BODY")"
[ "$top_is_branches_only" = "true" ] \
  || _die TOP_KEYS "계약 어긋남 — 최상위 칸이 branches 하나가 아니다(칸 ${top_keys_n} 개)" 5

jq -e '.branches | type == "array"' >/dev/null 2>&1 <<<"$BODY" \
  || _die BRANCHES_NOT_ARRAY "계약 어긋남 — branches 가 배열이 아니다" 5

# **빈 배열은 운다.** 갈래 수는 서버가 정하지만 0 은 계약 위반이고, 0 을 조용히 지나면 아래
# 「낡은 갈래가 있는가」가 **공허하게 참**이 되어 감시가 아무것도 보지 않는다.
count="$(jq -r '.branches | length' <<<"$BODY")"
[ "$count" -gt 0 ] \
  || _die BRANCHES_EMPTY "계약 어긋남 — branches 가 비었다(갈래 0 은 감시를 공허하게 만든다)" 5

# 줄이 **객체인지 먼저** 묻는다. 아래 `keys` 는 객체가 아닌 원소에서 **jq 자신의 런타임 오류**로
# 끊기고, 그 코드가 우연히 5 라 등식만 보면 통과로 읽힌다 — 그런데 사유 줄은 jq 의 것이라
# `pulse-check:` 줄이 없고, runbook §9.7 이 기대하는 「마지막 줄이 사유를 적는다」가 깨진다.
jq -e '[.branches[] | type == "object"] | all' >/dev/null 2>&1 <<<"$BODY" \
  || _die ROW_NOT_OBJECT "계약 어긋남 — branches 의 원소가 객체가 아니다" 5

# 같은 부류의 함정을 피해 **계수**로 센다 — 키 집합이 비면(`{}`) 보고 문자열이 빌 수 있다.
bad_keys_n="$(jq -r '[.branches[] | keys | join(",")] | map(select(. != "branch,verdict")) | length' \
  <<<"$BODY")"
[ "$bad_keys_n" = "0" ] \
  || _die ROW_KEYS "계약 어긋남 — 갈래 줄의 칸이 branch·verdict 둘이 아닌 줄 ${bad_keys_n} 개" 5

# **갈래 이름의 꼴도 본다** — 어휘는 닫지 않는다(갈래가 늘면 그 열거가 거짓 경보가 된다) 지만
# **타입과 비어 있지 않음**은 요구한다: 숫자나 빈 문자열이 오면 wire 꼴이 깨진 것이고, 그 상태를
# 지나가면 아래 판정 축이 「무엇의」 판정인지 모르는 채 돈다.
# **계수로 센다, 보고 문자열로 세지 않는다**: 어긋난 값이 빈 문자열이면 보고가 비고, 「빈 보고 =
# 위반 0」이라는 전제가 **그 값에서만** 거짓이 된다(가드의 fixture 가 이것을 잡았다).
bad_branch_n="$(jq -r '[.branches[] | select((.branch | type != "string") or (.branch == ""))] | length' \
  <<<"$BODY")"
[ "$bad_branch_n" = "0" ] \
  || _die BRANCH_NAME "계약 어긋남 — 갈래 이름이 비어 있지 않은 문자열이 아닌 줄 ${bad_branch_n} 개" 5

# 어휘 밖 값은 **계수만** 센다(⑥ — 그 값은 계약 밖이므로 원문을 로그에 싣지 않는다).
unknown_n="$(jq -r --arg vocab "${QUIET_VERDICTS} ${ALARM_VERDICTS}" \
  '($vocab | split(" ")) as $v | [.branches[] | select((.verdict | type != "string") or (.verdict as $x | $v | index($x) | not))] | length' \
  <<<"$BODY")"
[ "$unknown_n" = "0" ] \
  || _die VERDICT_VOCAB "계약 어긋남 — 판정이 닫힌 어휘 밖인 줄 ${unknown_n} 개(값은 싣지 않는다 — host 로그를 본다)" 5

# **필수 갈래 집합 등식**(Codex r1 ②) — 각 이름이 **정확히 한 번**이다. 뺌·중복·덧붙임 모두
# 계약 어긋남이다. 여기 와서야 재는 이유: 위의 줄 꼴 술어들이 먼저 통과해야 「이름」이라는 것이
# 비어 있지 않은 문자열임이 보장되고, 그때 비로소 집합 비교가 뜻을 갖는다.
#
# **등식인 사유**: 부분집합(「필요한 것이 있다」)으로 두면 계약 밖 갈래가 조용히 늘고, 그것은
# 동의 밖의 공개다. 반대로 상위집합만 보면 뺌이 조용하다 — 그 뺌이 이 finding 의 사고다.
# **줄이 아니라 값으로 비교한다**(verifier r2 L1). 줄 단위 비교는 이름에 **개행이 든 한 줄**을
# 등재본 둘과 같게 만든다 — 갈래 하나가 사라진 응답이 그 꼴로 조용히 통과했다(실측). 양쪽을 jq 의
# 배열 값으로 만들면 원소 경계가 데이터 안의 문자와 무관해지고, **정렬도 한 쪽 규칙**(jq 의
# 코드포인트)으로 모인다(셸 `sort` 의 로케일과 섞이지 않는다).
registry_json="$(printf '%s\n' "$REQUIRED_BRANCHES" | jq -Rsc 'split("\n") | map(select(length > 0)) | sort')"
seen_json="$(jq -c '[.branches[].branch] | sort' <<<"$BODY")"
if [ "$seen_json" != "$registry_json" ]; then
  counts="$(jq -nr --argjson reg "$registry_json" --argjson seen "$seen_json" \
    '"\(($reg - $seen) | length) \(($seen - $reg) | length) \((($seen | length) - ($seen | unique | length)))"')"
  _die BRANCH_SET "계약 어긋남 — 갈래 집합이 등재본과 다르다(빠짐·계약 밖·중복 = ${counts}). 운영에 올라간 판이 저장소보다 오래됐는가를 먼저 본다" 5
fi

# 이 보고는 이름과 판정을 **싣는다** — ⑥ 의 예외다. 이 자리에 오면 갈래 이름은 **등재본과
# 집합 등식**을 통과했고 판정은 **닫힌 어휘** 안이다: 둘 다 우리가 정한 값이고 계약 밖 내용이
# 섞일 자리가 없다. 그리고 그 두 값이 곧 처방이다(어느 갈래의 수집을 보는가).
stale="$(jq -r --arg alarm "$ALARM_VERDICTS" \
  '($alarm | split(" ")) as $a | [.branches[] | select(.verdict as $x | $a | index($x)) | (.branch | tostring) + "=" + (.verdict | tostring)] | join(" ")' \
  <<<"$BODY")"
stale_n="$(jq -r --arg alarm "$ALARM_VERDICTS" \
  '($alarm | split(" ")) as $a | [.branches[] | select(.verdict as $x | $a | index($x))] | length' \
  <<<"$BODY")"
[ "$stale_n" = "0" ] \
  || _die STALE "낡음 — ${stale} (갈래 ${stale_n} · 서비스는 있다: 수집 unit 과 공백을 본다)" 6

_say OK "갈래 ${count} · 전부 조용(${QUIET_VERDICTS// /·})"

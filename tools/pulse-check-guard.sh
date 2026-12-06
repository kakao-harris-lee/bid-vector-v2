#!/usr/bin/env bash
# M17/17M — `tools/pulse-check.sh` 의 **판정 술어를 fixture 로 잰다**(계약 D-6).
#
#     ./tools/pulse-check-guard.sh
#
# **왜 워크플로 인라인이 아니라 스크립트 + 이 게이트인가**: 밖의 감시는 「운영이 멈췄다」를 아는
# 유일한 자리인데, 그 술어가 YAML 안의 인라인 셸이면 **어긋났을 때 아는 길이 없다** — 고장이
# 운영 정지와 겹칠 때만 드러나고, 그때는 조용하다는 것이 바로 고장의 모양이다. 술어를 저장소
# 스크립트로 꺼내면 여기서 fixture 로 잴 수 있다.
#
# **실 TLS 로 잰다.** 가짜 응답을 파일로 먹이는 길(`--response-file` 류)을 스크립트에 두지 않는다 —
# 그 인자가 곧 우회 표면이고, 측정하는 경로도 production 경로가 아니다. 대신 자가 서명 인증서로
# 뜬 임시 https 서버에 `--origin` 을 걸고, 신뢰는 `CURL_CA_BUNDLE`(curl 의 환경 변수)로 준다 —
# **스크립트에는 아무 인자도 더하지 않는다.**
#
# 재는 것: 정상 · NOT_JUDGED 섞임 · STALE · NEVER_COLLECTED · 칸 추가 · 어휘 밖 · **필수 갈래
# 빠짐·중복·계약 밖 갈래**(Codex r1 ②) · **계약 밖 값의 로그 비노출**(⑥) · 빈 배열 ·
# JSON 아님 · 최상위 칸 교체 · 429 한 번(뒤가 정상이면 조용) · 429 이어짐 · 5xx · 연결 실패 ·
# 평문 origin · 변수 부재 · **등재본 부재·빈 등재본** · **한 걸음(`tools/pulse-run.sh`)이 두 축을
# 다 재고 코드를 합치는가**.
#
# **경우마다 (종료 코드, 사유 표지) 쌍을 단언한다**(verifier r1 H1). 코드만 보면 안 되는 사유:
# 계약 위반 사유가 **전부 코드 5** 라서 등식이 「맞는 코드, **틀린 사유**」를 통과시킨다. 실제로
# 그 일이 있었다 — 「어휘 밖 판정」 경우의 본문이 따옴표 때문에 JSON 이 아니어서 **첫 술어**
# (「JSON 객체가 아니다」)에서 끊겼고, 코드 5 가 같아 초록이었다. 그 경우는 이름이 말하는 축을
# 재지 않았고, 어휘 술어를 지우는 변이를 잡지 못했다. 표지는 `pulse-check.sh` 가 **마지막 줄**에
# 찍는 고정 문자열이고, 그 줄은 runbook §9.7 이 운영자에게 읽으라고 적는 바로 그 줄이다.
#
# **변이 음성 대조**를 끝에 둔다: 어휘를 넓힌 판본은 「어휘 밖」 경우에서 **조용해져야** 한다.
# 그 대조가 없으면 이 게이트가 무엇이든 통과시키는 상태와 구별되지 않는다.
set -euo pipefail

_die() { echo "pulse-check-guard: $1" >&2; exit "${2:-1}"; }

cd "$(dirname "$0")/.."
SCRIPT="./tools/pulse-check.sh"
[ -x "$SCRIPT" ] || _die "$SCRIPT 가 실행 가능하지 않다" 2
for t in python3 openssl curl jq; do
  command -v "$t" >/dev/null 2>&1 || _die "${t} 가 필요하다" 2
done

WORK="$(mktemp -d)"
SERVER_PID=""
# shellcheck disable=SC2064
trap "[ -n \"\$SERVER_PID\" ] && kill \$SERVER_PID 2>/dev/null; rm -rf '$WORK'" EXIT

openssl req -x509 -newkey rsa:2048 -nodes -keyout "$WORK/key.pem" -out "$WORK/cert.pem" \
  -days 2 -subj '/CN=localhost' -addext 'subjectAltName=DNS:localhost' >/dev/null 2>&1 \
  || _die "테스트 인증서를 만들지 못했다" 2
export CURL_CA_BUNDLE="$WORK/cert.pem"

cat > "$WORK/server.py" <<'PY'
import http.server, json, os, ssl, sys, threading

STATE = {"i": 0}
# 한 번의 실행에서 **차례대로** 내놓는 (코드, 본문) 목록 — 429 뒤에 무엇이 오는지를 재려면
# 응답이 호출 순서에 따라 달라져야 한다.
SCRIPT = json.load(open(os.environ["PULSE_FIXTURE"]))

class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        i = min(STATE["i"], len(SCRIPT) - 1)
        STATE["i"] += 1
        code, body = SCRIPT[i]["code"], SCRIPT[i]["body"]
        payload = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def log_message(self, *a):
        pass

ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
ctx.load_cert_chain(os.environ["PULSE_CERT"], os.environ["PULSE_KEY"])
srv = http.server.HTTPServer(("127.0.0.1", 0), H)
srv.socket = ctx.wrap_socket(srv.socket, server_side=True)
print(srv.server_address[1], flush=True)
srv.serve_forever()
PY

FAILS=0
# **돈 경우를 센다.** 종료 코드 0 은 「전부 통과」와 「아무것도 돌지 않았다」를 가르지 못한다 —
# 끝에서 이 수를 기대값과 등식으로 맞대야 조용히 빠진 경우가 붉어진다.
RAN=0
EXPECT_CASES=44
_fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

# 한 경우를 잰다: fixture(JSON 배열) → 임시 https 서버 → 스크립트 → **종료 코드 등식**.
# 실제 코드는 `CASE_RC` 로 낸다 — stdout 으로 돌려주면 진행 줄과 섞여 비교가 글자 비교가 된다.
CASE_RC=""
# 마지막 `pulse-check:` 줄의 표지. 줄이 없으면 빈 문자열이고 그때 등식이 붉는다 — 그 상태가
# 바로 「스크립트가 아니라 jq 가 죽었다」다(verifier r1 L1).
_case_tag() { command grep -oE 'pulse-check: \[[A-Z_0-9]+\]' "$WORK/out" | tail -1 | tr -d 'a-z-: []'; }
# 경우 하나의 **판정**. 서버가 필요한 경우(`_case`)와 아닌 경우(`_config_case`)가 같은 꼴을 쓴다 —
# 베껴 두면 한쪽만 고쳐지는 날이 오고(쌍 등식이 한 자리에서만 서는 상태), 중복 래칫이 그 사본을
# 먼저 잡는다(실측: 셸 중복 5 → 6).
_verdict() {
  local name="$1" expect="$2" expect_tag="$3" rc="$4" tag
  RAN=$((RAN + 1))
  tag="$(_case_tag)"
  if [ "$rc" = "$expect" ] && [ "$tag" = "$expect_tag" ]; then
    echo "  ok  ${name} → ${rc} [${tag}]"
  else
    _fail "${name} — 기대 ${expect}[${expect_tag}] · 실제 ${rc}[${tag}]: $(tail -1 "$WORK/out")"
  fi
}

_case() {
  local name="$1" expect="$2" expect_tag="$3" fixture="$4" script="${5:-$SCRIPT}" port rc
  printf '%s' "$fixture" > "$WORK/fixture.json"
  # **포트 파일을 먼저 비운다**(code review LOW-4). 비우지 않으면 배경 자식의 절단보다 부모의 첫
  # `cat` 이 앞설 수 있고, 그때 읽히는 것은 **앞 경우의 포트**다 — 그 서버는 이미 죽었으므로
  # 기대가 4 인 경우에서 **거짓 초록**, 그 밖에서는 흔들리는 붉음이 된다.
  : > "$WORK/port"
  PULSE_FIXTURE="$WORK/fixture.json" PULSE_CERT="$WORK/cert.pem" PULSE_KEY="$WORK/key.pem" \
    python3 "$WORK/server.py" > "$WORK/port" 2>/dev/null &
  SERVER_PID=$!
  for _ in $(seq 1 50); do
    port="$(cat "$WORK/port" 2>/dev/null || true)"
    [ -n "$port" ] && break
    sleep 0.1
  done
  CASE_RC=""
  [ -n "$port" ] || { _fail "$name — 임시 서버가 포트를 내지 않았다"; kill "$SERVER_PID" 2>/dev/null || true; return; }

  set +e
  "$script" --origin "https://localhost:${port}" --retry-delay-seconds 0 >"$WORK/out" 2>&1
  rc=$?
  set -e
  kill "$SERVER_PID" 2>/dev/null || true
  wait "$SERVER_PID" 2>/dev/null || true
  SERVER_PID=""

  CASE_RC="$rc"
  _verdict "$name" "$expect" "$expect_tag" "$rc"
}

_body() { printf '{"branches":%s}' "$1"; }
FRESH_TWO='[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]'
_one() { printf '[{"code":%s,"body":%s}]' "$1" "$(jq -Rs . <<<"$2")"; }

# **어휘 밖 fixture 는 한 벌이고 원본과 변이본이 그것을 그대로 받는다**(Codex r1 ⑦). 앞 판은
# 이 자리를 셸 따옴표를 escape 한 식으로 만들어 **JSON 자체가 깨졌고**, 그래서 원본의 기대 5 가
# 「어휘를 봤다」가 아니라 「jq 파싱이 실패했다」로 충족됐다 — 어휘 검사를 지우는 변이를 그 경우가
# 잡지 못한다. 변이 대조는 **같은 입력**에서만 통제군이다.
#
# 두 갈래를 다 싣는 이유: 필수 갈래 집합 등식(②)이 먼저 붉으면 이 경우가 어휘 축을 재지 못한다.
UNKNOWN_VERDICT_BODY="$(_body '[{"branch":"NOTICE_LIST","verdict":"PROBABLY_OK"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')"
jq -e 'type == "object"' >/dev/null 2>&1 <<<"$UNKNOWN_VERDICT_BODY" \
  || _die "어휘 밖 fixture 가 유효한 JSON 이 아니다 — 이 경우가 파싱 실패로 충족된다(⑦)" 2

echo "== 응답 꼴 fixture — 종료 코드 등식"
_case "정상(전 갈래 FRESH)" 0 OK "$(_one 200 "$(_body "$FRESH_TWO")")"
_case "NOT_JUDGED 섞임(조용)" 0 OK \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"NOT_JUDGED"}]')")"
_case "STALE" 6 STALE \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"STALE"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "NEVER_COLLECTED" 6 STALE \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"NEVER_COLLECTED"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "칸 추가(coveredThrough)" 5 ROW_KEYS \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH","coveredThrough":"2026-12-04"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "어휘 밖 판정" 5 VERDICT_VOCAB "$(_one 200 "$UNKNOWN_VERDICT_BODY")"
# **빈 값 둘**(빈 판정 · 빈 키 집합)이 따로 있는 이유: 이 술어들의 앞 판은 위반을 **보고 문자열의
# 비어 있지 않음**으로 판정해, 어긋난 값이 빈 문자열일 때 보고가 비고 위반 0 으로 읽혔다. 세 자리를
# 계수로 바꿨으므로 세 자리마다 경우가 있어야 한다.
_case "판정이 빈 문자열" 5 VERDICT_VOCAB \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":""},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "갈래 줄의 키 집합이 빈 객체" 5 ROW_KEYS "$(_one 200 "$(_body '[{}]')")"
_case "갈래 이름이 숫자" 5 BRANCH_NAME \
  "$(_one 200 "$(_body '[{"branch":5,"verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "갈래 이름이 빈 문자열" 5 BRANCH_NAME \
  "$(_one 200 "$(_body '[{"branch":"","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
# **필수 갈래 축**(Codex r1 ②) — 셋 다 「줄 꼴은 성하고 집합이 다르다」다. 앞 판은 이 셋을
# 전부 통과시켰다: `NOTICE_LIST` 가 통째로 없어도 남은 갈래가 조용하면 전체가 조용했다.
_case "필수 갈래 하나 빠짐(남은 갈래는 조용)" 5 BRANCH_SET \
  "$(_one 200 "$(_body '[{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "같은 갈래 두 번" 5 BRANCH_SET \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
# **개행이 든 이름**(verifier r2 L1). 줄 단위로 비교하던 앞 판에서는 이 한 줄이 등재본 **둘**과
# 같아져 `rc=0 [OK] 갈래 1` 이었다 — 갈래 하나가 사라진 응답이 조용히 통과했다. 집합 등식을 JSON
# 값 비교로 올렸으므로 이제 이름 **하나**로 센다.
_case "갈래 이름에 개행이 들었다" 5 BRANCH_SET \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST\nOPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "계약 밖 갈래가 늘었다" 5 BRANCH_SET \
  "$(printf '[{"code":200,"body":%s}]' "$(jq -Rs . <<<"$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"},{"branch":"SOMETHING_NEW","verdict":"FRESH"}]')")")"

# **계약 밖 값이 로그에 남지 않는다**(Codex r1 ⑥) — 중첩 객체에 표지를 심고, 종료 코드 등식과
# **표지 부재**를 함께 요구한다. stdout·stderr 를 한 파일로 받으므로 한 번의 검사가 둘을 본다.
PULSE_MARKER="ZZMARKERZZ7f3a"
_case "판정이 중첩 객체(표지 심음)" 5 VERDICT_VOCAB \
  "$(_one 200 "$(_body "[{\"branch\":\"NOTICE_LIST\",\"verdict\":{\"inner\":\"${PULSE_MARKER}\"}},{\"branch\":\"OPENING_RESULT_LIST\",\"verdict\":\"FRESH\"}]")")"
if command grep -qF "$PULSE_MARKER" "$WORK/out"; then
  _fail "계약 밖 값이 출력에 남았다 — 깨진 응답의 내용이 Actions 로그에 보존된다(⑥)"
else
  echo "  ok  계약 밖 값이 stdout·stderr 어디에도 없다"
fi

# 원소가 **객체가 아닌** 꼴 셋. 앞 판에서 이 셋은 `keys` 가 jq 런타임 오류로 끊기는 자리였고,
# jq 의 종료 코드가 **우연히 5** 라 코드 등식만으로는 통과처럼 보였다 — 표지 단언이 그 우연을 가른다.
_case "갈래 원소가 문자열" 5 ROW_NOT_OBJECT "$(_one 200 "$(_body '["x"]')")"
_case "갈래 원소가 수" 5 ROW_NOT_OBJECT "$(_one 200 "$(_body '[1]')")"
_case "갈래 원소가 null" 5 ROW_NOT_OBJECT "$(_one 200 "$(_body '[null]')")"
_case "빈 branches" 5 BRANCHES_EMPTY "$(_one 200 "$(_body '[]')")"
_case "JSON 아님" 5 BODY_NOT_OBJECT "$(_one 200 'not json at all')"
_case "최상위 칸 교체" 5 TOP_KEYS "$(_one 200 '{"rows":[]}')"
_case "최상위 칸 추가" 5 TOP_KEYS \
  "$(printf '[{"code":200,"body":%s}]' "$(jq -Rs . <<<"{\"branches\":${FRESH_TWO},\"releaseId\":\"abc\"}")")"

echo "== 도달 축 — 429 · 5xx · 연결 실패"
# 429 **한 번** 뒤에 정상이 오면 조용하다(상한은 도달 실패가 아니다).
_case "429 한 번 뒤 정상(조용)" 0 OK \
  "$(printf '[{"code":429,"body":%s},{"code":200,"body":%s}]' \
    "$(jq -Rs . <<<'rate limited')" "$(jq -Rs . <<<"$(_body "$FRESH_TWO")")")"
# **이어지는 429 는 운다** — 신선도 축을 무기한 미지로 만드는 유일한 상태다.
_case "429 이어짐" 7 THROTTLED \
  "$(printf '[{"code":429,"body":%s},{"code":429,"body":%s}]' \
    "$(jq -Rs . <<<'rate limited')" "$(jq -Rs . <<<'rate limited')")"
_case "500" 4 STATUS_NOT_200 "$(_one 500 '{"code":"INTERNAL_ERROR"}')"
_case "404(경로가 사라졌다)" 4 STATUS_NOT_200 "$(_one 404 '{"code":"NOT_FOUND"}')"

echo "== 설정 축 — 연결 실패 · 평문 · 변수 부재"
# 서버가 필요 없는 넷이다. **여기도 (코드, 표지) 쌍으로 잰다** — 「3 이면 아무 3 이나 좋다」로
# 두면 인자 검사와 변수 부재가 같은 값이 되고, 그 둘은 처방이 다르다(운영자가 고치는 자리가 다르다).
dead_port="$(python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1]);s.close()')"
_config_case() {
  local name="$1" expect="$2" expect_tag="$3" script="$SCRIPT" rc
  shift 3
  # `--script <경로>` 는 **이 가드의 인자**이고 술어에 넘기지 않는다(스크립트에 우회 표면을
  # 더하지 않는다 — 그 인자가 곧 가짜 응답을 먹이는 길이 된다). **자리를 보지 않고 전수로**
  # 거른다(code review r3): 위치로 보면 인자 순서를 바꾸는 날 조용히 술어에 넘어간다.
  local args=()
  while [ "$#" -gt 0 ]; do
    if [ "$1" = "--script" ]; then script="$2"; shift 2; else args+=("$1"); shift; fi
  done
  set -- ${args[@]+"${args[@]}"}
  set +e
  "$script" "$@" >"$WORK/out" 2>&1
  rc=$?
  set -e
  _verdict "$name" "$expect" "$expect_tag" "$rc"
}
_config_case "연결 실패" 4 UNREACHABLE --origin "https://127.0.0.1:${dead_port}"
_config_case "평문 origin" 3 ORIGIN_NOT_HTTPS --origin "http://localhost:1"
_config_case "변수 부재" 3 ORIGIN_EMPTY
_config_case "정수 아닌 지연" 3 RETRY_DELAY_NOT_INT --origin "https://localhost:1" --retry-delay-seconds x
_config_case "알 수 없는 인자" 3 ARG_UNKNOWN --origin "https://localhost:1" --nope
_config_case "인자 값 누락" 3 ARG_MISSING_VALUE --origin

echo "== 등재본 축 — 없는 자리 · 빈 등재본"
# Codex r1 ② 가 세운 축의 **실패 처방**이 측정 밖이었다(code review r2 LOW-6). 사본을 `tools/`
# 아래에 두고 `config/` 를 그 옆에 둔다 — 스크립트는 자기 위치 기준으로 등재본을 찾으므로 그 자리를
# 비우거나 비워 두면 각각의 표지가 선다.
REG_REL="config/quality/public-freshness-branches.txt"
mkdir -p "$WORK/noreg/tools"
cp "$SCRIPT" "$WORK/noreg/tools/pulse-check.sh"
chmod +x "$WORK/noreg/tools/pulse-check.sh"
mkdir -p "$WORK/emptyreg/tools" "$WORK/emptyreg/$(dirname "$REG_REL")"
cp "$SCRIPT" "$WORK/emptyreg/tools/pulse-check.sh"
chmod +x "$WORK/emptyreg/tools/pulse-check.sh"
: > "$WORK/emptyreg/$REG_REL"
_config_case "등재본이 없다" 3 REGISTRY_MISSING --origin "https://localhost:1" \
  --script "$WORK/noreg/tools/pulse-check.sh"
_config_case "등재본이 비었다" 3 REGISTRY_EMPTY --origin "https://localhost:1" \
  --script "$WORK/emptyreg/tools/pulse-check.sh"

echo "== 한 걸음(pulse-run.sh) — 두 축을 다 재고 코드를 합친다"
# **왜 여기서 재는가**(verifier r2 H2r2): 이 논리는 워크플로의 `run:` 본문에 있었고, YAML 파서에게
# 그 안은 그냥 문자열이라 구조 판정이 정규식으로 읽을 수밖에 없었다 — 그 층에서 감시를 조용히 끄는
# 편집 다섯이 초록이었다. 논리를 저장소 스크립트로 옮겼으니 **여기서 fixture 로 잰다**.
#
# 술어 둘을 **가짜 형제**로 둔다(`$0` 옆에서 찾는다). 진짜 `prod-cert-check.sh` 는 밖으로 TLS 를
# 열므로 이 자리에서 부르지 않는다 — 재는 것은 **합치는 규칙**이지 인증서 판정이 아니다.
STEP="$WORK/step"
mkdir -p "$STEP"
cp tools/pulse-run.sh "$STEP/pulse-run.sh"
chmod +x "$STEP/pulse-run.sh"
cat > "$STEP/pulse-check.sh" <<'FAKE'
#!/usr/bin/env bash
echo "fake-pulse-check $*" >> "$STEP_LOG"
exit "${FAKE_RC_FRESHNESS:-0}"
FAKE
cat > "$STEP/prod-cert-check.sh" <<'FAKE'
#!/usr/bin/env bash
echo "fake-cert $*" >> "$STEP_LOG"
exit "${FAKE_RC_CERT:-0}"
FAKE
chmod +x "$STEP/pulse-check.sh" "$STEP/prod-cert-check.sh"

# **임계는 runbook 이 정본**이다(verifier r3 M2). 가드가 리터럴 30 을 들면 그 수가 셋째 사본이
# 된다 — 여기서는 runbook 에서 읽고, 「한 걸음 ↔ runbook」 텍스트 등식은 `pulse-workflow-check.sh`
# 가 따로 든다. 두 축이 사슬로 묶인다: 한 걸음이 다른 수를 넘기면 **이 등식**이 붉고, 한 걸음과
# runbook 이 갈리면 **그 등식**이 붉는다.
RB_MIN_DAYS="$(command grep -oE '[-][-]min-days[[:space:]]+[0-9]+' docs/runbook/m7-7f-production.md \
  | command grep -oE '[0-9]+' | LC_ALL=C sort -u)"
[ "$(printf '%s\n' "$RB_MIN_DAYS" | command grep -c .)" = "1" ] \
  || _die "runbook 의 --min-days 가 한 값이 아니다 — 기대 인자를 만들 수 없다(판정 불가)" 2

# (이름, 기대 코드, 신선도 코드, 인증서 코드, origin, 기대 **술어** 호출 수, 기대 **인증서** 호출 수)
#
# **받은 인자를 등식으로 단언한다**(verifier r3 M2). 호출 **수**만 세면 임계를 1 로 바꾸거나 술어에
# 리터럴 주소를 넘기는 변이가 지나간다 — 둘 다 「돌긴 돈다」이고 수로는 같다. 기대 로그는 두 줄
# 전부이고(술어 · 인증서), 인증서를 부르지 않는 경우는 첫 줄만이다.
_step_case() {
  local name="$1" expect="$2" fresh="$3" cert="$4" origin="$5" want_check="$6" want_cert="$7"
  local rc calls checks want_log got_log
  : > "$WORK/step.log"
  set +e
  STEP_LOG="$WORK/step.log" FAKE_RC_FRESHNESS="$fresh" FAKE_RC_CERT="$cert" \
    BIDVECTOR_PUBLIC_ORIGIN="$origin" "$STEP/pulse-run.sh" >"$WORK/out" 2>&1
  rc=$?
  set -e
  calls="$(command grep -c '^fake-cert ' "$WORK/step.log" || true)"
  checks="$(command grep -c '^fake-pulse-check ' "$WORK/step.log" || true)"
  want_log=""
  [ "$want_check" = "0" ] || want_log="fake-pulse-check --origin ${origin}"
  if [ "$want_cert" != "0" ]; then
    local host="${origin#https://}"
    host="${host%%/*}"
    [ -z "$want_log" ] || want_log="${want_log}
"
    want_log="${want_log}fake-cert ${host} --connect ${host}:443 --min-days ${RB_MIN_DAYS}"
  fi
  # 꼬리 공백만 다듬는다(빈 origin 은 `$*` 에서 꼬리 공백 하나를 남긴다).
  got_log="$(sed 's/[[:space:]]*$//' "$WORK/step.log")"
  want_log="$(printf '%s' "$want_log" | sed 's/[[:space:]]*$//')"
  RAN=$((RAN + 1))
  if [ "$rc" = "$expect" ] && [ "$calls" = "$want_cert" ] && [ "$checks" = "$want_check" ] \
    && [ "$got_log" = "$want_log" ]; then
    echo "  ok  ${name} → ${rc} · 술어 ${checks} · 인증서 ${calls} · 인자 등식"
  else
    _fail "${name} — 기대 ${expect}/술어 ${want_check}/인증서 ${want_cert} · 실제 ${rc}/${checks}/${calls}; 인자 기대[${want_log}] 실제[${got_log}]"
  fi
}
ORIGIN_OK="https://pulse.example.test"
_step_case "둘 다 성하다" 0 0 0 "$ORIGIN_OK" 1 1
# **이 한 줄이 Codex ④ 의 요점이다**: 신선도가 붉어도 인증서를 **잰다**. 앞 판에서 step 둘을 두면
# Actions 가 뒤를 건너뛰어, 수집이 오래 멈춘 동안 만료가 한 번도 측정되지 않았다.
_step_case "신선도가 붉어도 인증서를 잰다" 6 6 0 "$ORIGIN_OK" 1 1
_step_case "인증서만 붉다" 1 0 1 "$ORIGIN_OK" 1 1
# 둘 다 붉으면 **신선도 코드**가 선다(runbook §9.7 의 표가 그 코드로 처방을 가른다).
_step_case "둘 다 붉으면 신선도가 먼저다" 6 6 1 "$ORIGIN_OK" 1 1
_step_case "도달 불가 + 인증서 판정 불가" 4 4 2 "$ORIGIN_OK" 1 1
# 꼴이 깨진 주소는 **인증서를 재기 전에** 끊는다(포트가 붙으면 `--connect host:port:443` 이 된다).
_step_case "origin 에 포트가 붙었다" 3 0 0 "https://pulse.example.test:8443" 1 0
_step_case "origin 이 비었다" 3 3 0 "" 1 0
# **재지 못하면 초록이 아니다**: 술어가 자리에 없으면 그 코드가 그대로 나간다(127).
cp "$STEP/pulse-check.sh" "$WORK/fake-pulse-check.sh"
rm -f "$STEP/pulse-check.sh"
_step_case "술어가 자리에 없다" 127 0 0 "$ORIGIN_OK" 0 1
# **가짜를 되돌려 놓는다**(code review r3). 진짜 술어를 그 자리에 두면 뒤에 오는 경우가 실물을
# 부르고, 실물은 밖으로 TLS 를 연다 — 이 가드의 「밖으로 나가는 호출 0」이 그 한 줄로 깨진다.
cp "$WORK/fake-pulse-check.sh" "$STEP/pulse-check.sh"
chmod +x "$STEP/pulse-check.sh"

echo "== 변이 음성 대조 — 어휘를 넓힌 판본은 「어휘 밖」에서 조용해진다"
# **바꿔치운다**(더하지 않는다): 닫힌 어휘 줄에 어휘 밖 값을 보태면 그 경우가 통과해야 한다.
# 통과하지 않으면 위의 「어휘 밖 → 5」가 그 줄 때문에 붉은 것이 아니라는 뜻이고, 이 게이트는
# 무엇이든 통과시키는 상태와 구별되지 않는다.
# **변이 사본도 `tools/` 아래에 둔다**: 술어가 등재본을 자기 위치 기준 한 자리에서만 찾으므로
# (code review r2 LOW-7 로 되돌아보기 분기를 지웠다) 사본 옆에 저장소와 같은 꼴을 세운다.
MUT_ROOT="$WORK/mut"
mkdir -p "$MUT_ROOT/tools" "$MUT_ROOT/$(dirname "$REG_REL")"
cp "$REG_REL" "$MUT_ROOT/$REG_REL"
MUTANT="$MUT_ROOT/tools/mutant.sh"
sed 's/^readonly QUIET_VERDICTS="FRESH NOT_JUDGED"$/readonly QUIET_VERDICTS="FRESH NOT_JUDGED PROBABLY_OK"/' \
  "$SCRIPT" > "$MUTANT"
chmod +x "$MUTANT"
cmp -s "$SCRIPT" "$MUTANT" && _fail "변이가 아무것도 바꾸지 않았다 — 앵커가 어긋났다(음성 대조가 공허하다)"
_case "변이 판본 · 어휘 밖" 0 OK "$(_one 200 "$UNKNOWN_VERDICT_BODY")" "$MUTANT"
[ "$CASE_RC" = "0" ] \
  || _fail "변이 판본이 조용해지지 않았다(${CASE_RC}) — 어휘 줄이 그 판정을 지지 않는다"

# **둘째 변이**(Codex r1 ②의 통제군) — 집합 등식 판정을 끄면 「필수 갈래 빠짐」이 조용해져야 한다.
# 조용해지지 않으면 위의 그 경우는 다른 줄 때문에 붉은 것이고, 집합 등식은 아무것도 지지 않는다.
MUTANT_SET="$MUT_ROOT/tools/mutant-set.sh"
sed 's/^if \[ "$seen_json" != "$registry_json" \]; then$/if false; then/' "$SCRIPT" > "$MUTANT_SET"
chmod +x "$MUTANT_SET"
cmp -s "$SCRIPT" "$MUTANT_SET" && _fail "집합 등식 변이가 아무것도 바꾸지 않았다 — 앵커가 어긋났다"
_case "변이 판본 · 필수 갈래 빠짐" 0 OK \
  "$(_one 200 "$(_body '[{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")" "$MUTANT_SET"
[ "$CASE_RC" = "0" ] \
  || _fail "집합 등식 변이본이 조용해지지 않았다(${CASE_RC}) — 그 등식이 그 판정을 지지 않는다"

[ "$RAN" = "$EXPECT_CASES" ] \
  || _fail "돈 경우가 ${RAN} 이고 기대는 ${EXPECT_CASES} 다 — 조용히 빠진 경우가 있다"

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-check-guard: FAIL ${FAILS}" >&2
  exit 1
fi
echo "pulse-check-guard: OK — 경우 ${RAN}(기대 ${EXPECT_CASES}) 전부 (종료 코드, 사유 표지) 등식 · 변이 음성 대조 2 · 계약 밖 값 비노출 1"

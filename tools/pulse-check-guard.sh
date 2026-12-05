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
# 평문 origin · 변수 부재. 각 경우의 **종료 코드 등식**을 요구한다(「붉다」가 아니라 **어느 사유로**
# 붉은지까지 — 사유가 처방이기 때문이다).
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
EXPECT_CASES=28
_fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

# 한 경우를 잰다: fixture(JSON 배열) → 임시 https 서버 → 스크립트 → **종료 코드 등식**.
# 실제 코드는 `CASE_RC` 로 낸다 — stdout 으로 돌려주면 진행 줄과 섞여 비교가 글자 비교가 된다.
CASE_RC=""
_case() {
  local name="$1" expect="$2" fixture="$3" script="${4:-$SCRIPT}" port rc
  printf '%s' "$fixture" > "$WORK/fixture.json"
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
  RAN=$((RAN + 1))
  if [ "$rc" = "$expect" ]; then
    echo "  ok  ${name} → ${rc}"
  else
    _fail "${name} — 기대 ${expect} · 실제 ${rc}: $(tail -1 "$WORK/out")"
  fi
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
_case "정상(전 갈래 FRESH)" 0 "$(_one 200 "$(_body "$FRESH_TWO")")"
_case "NOT_JUDGED 섞임(조용)" 0 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"NOT_JUDGED"}]')")"
_case "STALE" 6 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"STALE"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "NEVER_COLLECTED" 6 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"NEVER_COLLECTED"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "칸 추가(coveredThrough)" 5 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH","coveredThrough":"2026-12-04"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "어휘 밖 판정" 5 "$(_one 200 "$UNKNOWN_VERDICT_BODY")"
# **빈 값 둘**(빈 판정 · 빈 키 집합)이 따로 있는 이유: 이 술어들의 앞 판은 위반을 **보고 문자열의
# 비어 있지 않음**으로 판정해, 어긋난 값이 빈 문자열일 때 보고가 비고 위반 0 으로 읽혔다. 세 자리를
# 계수로 바꿨으므로 세 자리마다 경우가 있어야 한다.
_case "판정이 빈 문자열" 5 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":""},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "갈래 줄의 키 집합이 빈 객체" 5 "$(_one 200 "$(_body '[{}]')")"
_case "갈래 이름이 숫자" 5 \
  "$(_one 200 "$(_body '[{"branch":5,"verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "갈래 이름이 빈 문자열" 5 \
  "$(_one 200 "$(_body '[{"branch":"","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
# **필수 갈래 축**(Codex r1 ②) — 셋 다 「줄 꼴은 성하고 집합이 다르다」다. 앞 판은 이 셋을
# 전부 통과시켰다: `NOTICE_LIST` 가 통째로 없어도 남은 갈래가 조용하면 전체가 조용했다.
_case "필수 갈래 하나 빠짐(남은 갈래는 조용)" 5 \
  "$(_one 200 "$(_body '[{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "같은 갈래 두 번" 5 \
  "$(_one 200 "$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")"
_case "계약 밖 갈래가 늘었다" 5 \
  "$(printf '[{"code":200,"body":%s}]' "$(jq -Rs . <<<"$(_body '[{"branch":"NOTICE_LIST","verdict":"FRESH"},{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"},{"branch":"SOMETHING_NEW","verdict":"FRESH"}]')")")"

# **계약 밖 값이 로그에 남지 않는다**(Codex r1 ⑥) — 중첩 객체에 표지를 심고, 종료 코드 등식과
# **표지 부재**를 함께 요구한다. stdout·stderr 를 한 파일로 받으므로 한 번의 검사가 둘을 본다.
PULSE_MARKER="ZZMARKERZZ7f3a"
_case "판정이 중첩 객체(표지 심음)" 5 \
  "$(_one 200 "$(_body "[{\"branch\":\"NOTICE_LIST\",\"verdict\":{\"inner\":\"${PULSE_MARKER}\"}},{\"branch\":\"OPENING_RESULT_LIST\",\"verdict\":\"FRESH\"}]")")"
if command grep -qF "$PULSE_MARKER" "$WORK/out"; then
  _fail "계약 밖 값이 출력에 남았다 — 깨진 응답의 내용이 Actions 로그에 보존된다(⑥)"
else
  echo "  ok  계약 밖 값이 stdout·stderr 어디에도 없다"
fi

_case "빈 branches" 5 "$(_one 200 "$(_body '[]')")"
_case "JSON 아님" 5 "$(_one 200 'not json at all')"
_case "최상위 칸 교체" 5 "$(_one 200 '{"rows":[]}')"
_case "최상위 칸 추가" 5 \
  "$(printf '[{"code":200,"body":%s}]' "$(jq -Rs . <<<"{\"branches\":${FRESH_TWO},\"releaseId\":\"abc\"}")")"

echo "== 도달 축 — 429 · 5xx · 연결 실패"
# 429 **한 번** 뒤에 정상이 오면 조용하다(상한은 도달 실패가 아니다).
_case "429 한 번 뒤 정상(조용)" 0 \
  "$(printf '[{"code":429,"body":%s},{"code":200,"body":%s}]' \
    "$(jq -Rs . <<<'rate limited')" "$(jq -Rs . <<<"$(_body "$FRESH_TWO")")")"
# **이어지는 429 는 운다** — 신선도 축을 무기한 미지로 만드는 유일한 상태다.
_case "429 이어짐" 7 \
  "$(printf '[{"code":429,"body":%s},{"code":429,"body":%s}]' \
    "$(jq -Rs . <<<'rate limited')" "$(jq -Rs . <<<'rate limited')")"
_case "500" 4 "$(_one 500 '{"code":"INTERNAL_ERROR"}')"
_case "404(경로가 사라졌다)" 4 "$(_one 404 '{"code":"NOT_FOUND"}')"

echo "== 설정 축 — 연결 실패 · 평문 · 변수 부재"
set +e
# 닫힌 포트: 열어서 포트를 받아 두고 닫은 뒤 그 자리를 찍는다(「아무도 듣지 않는다」).
dead_port="$(python3 -c 'import socket;s=socket.socket();s.bind(("127.0.0.1",0));print(s.getsockname()[1]);s.close()')"
"$SCRIPT" --origin "https://127.0.0.1:${dead_port}" >/dev/null 2>&1; rc_dead=$?
"$SCRIPT" --origin "http://localhost:1" >/dev/null 2>&1; rc_plain=$?
"$SCRIPT" >/dev/null 2>&1; rc_absent=$?
"$SCRIPT" --origin "https://localhost:1" --retry-delay-seconds x >/dev/null 2>&1; rc_badint=$?
set -e
[ "$rc_dead" = "4" ] || _fail "연결 실패 — 기대 4 · 실제 ${rc_dead}"
[ "$rc_plain" = "3" ] || _fail "평문 origin — 기대 3 · 실제 ${rc_plain}"
[ "$rc_absent" = "3" ] || _fail "변수 부재 — 기대 3 · 실제 ${rc_absent}"
[ "$rc_badint" = "3" ] || _fail "정수 아닌 지연 — 기대 3 · 실제 ${rc_badint}"
RAN=$((RAN + 4))
echo "  ok  연결 실패 → ${rc_dead} · 평문 → ${rc_plain} · 변수 부재 → ${rc_absent} · 정수 아님 → ${rc_badint}"

echo "== 변이 음성 대조 — 어휘를 넓힌 판본은 「어휘 밖」에서 조용해진다"
# **바꿔치운다**(더하지 않는다): 닫힌 어휘 줄에 어휘 밖 값을 보태면 그 경우가 통과해야 한다.
# 통과하지 않으면 위의 「어휘 밖 → 5」가 그 줄 때문에 붉은 것이 아니라는 뜻이고, 이 게이트는
# 무엇이든 통과시키는 상태와 구별되지 않는다.
MUTANT="$WORK/mutant.sh"
sed 's/^readonly QUIET_VERDICTS="FRESH NOT_JUDGED"$/readonly QUIET_VERDICTS="FRESH NOT_JUDGED PROBABLY_OK"/' \
  "$SCRIPT" > "$MUTANT"
chmod +x "$MUTANT"
cmp -s "$SCRIPT" "$MUTANT" && _fail "변이가 아무것도 바꾸지 않았다 — 앵커가 어긋났다(음성 대조가 공허하다)"
_case "변이 판본 · 어휘 밖" 0 "$(_one 200 "$UNKNOWN_VERDICT_BODY")" "$MUTANT"
[ "$CASE_RC" = "0" ] \
  || _fail "변이 판본이 조용해지지 않았다(${CASE_RC}) — 어휘 줄이 그 판정을 지지 않는다"

# **둘째 변이**(Codex r1 ②의 통제군) — 집합 등식 판정을 끄면 「필수 갈래 빠짐」이 조용해져야 한다.
# 조용해지지 않으면 위의 그 경우는 다른 줄 때문에 붉은 것이고, 집합 등식은 아무것도 지지 않는다.
MUTANT_SET="$WORK/mutant-set.sh"
sed 's/^if \[ "$seen_sorted" != "$registry_sorted" \]; then$/if false; then/' "$SCRIPT" > "$MUTANT_SET"
chmod +x "$MUTANT_SET"
cmp -s "$SCRIPT" "$MUTANT_SET" && _fail "집합 등식 변이가 아무것도 바꾸지 않았다 — 앵커가 어긋났다"
_case "변이 판본 · 필수 갈래 빠짐" 0 \
  "$(_one 200 "$(_body '[{"branch":"OPENING_RESULT_LIST","verdict":"FRESH"}]')")" "$MUTANT_SET"
[ "$CASE_RC" = "0" ] \
  || _fail "집합 등식 변이본이 조용해지지 않았다(${CASE_RC}) — 그 등식이 그 판정을 지지 않는다"

[ "$RAN" = "$EXPECT_CASES" ] \
  || _fail "돈 경우가 ${RAN} 이고 기대는 ${EXPECT_CASES} 다 — 조용히 빠진 경우가 있다"

if [ "$FAILS" -gt 0 ]; then
  echo "pulse-check-guard: FAIL ${FAILS}" >&2
  exit 1
fi
echo "pulse-check-guard: OK — 경우 ${RAN}(기대 ${EXPECT_CASES}) 전부 종료 코드 등식 · 변이 음성 대조 2 · 계약 밖 값 비노출 1"

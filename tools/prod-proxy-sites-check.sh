#!/usr/bin/env bash
# M7/7F 본편 — 두 proxy site 와 운영 compose 의 **구조 등식**(D-7F2-2). 컨테이너를 띄우지 않는다 —
# `caddy adapt` 와 `docker compose config` 의 해석 결과만 본다.
#
#     ./tools/prod-proxy-sites-check.sh [--proxy-image <이미지>]
#
#   (S1) 두 site 의 공유 본문이 같다 — 로컬(`/etc/caddy/Caddyfile`)과 운영(`/etc/caddy/Caddyfile.prod`)을
#        **이미지 안에 구워진 바이트로** adapt 하고, site 라우트의 하위 라우트에서 운영의 HSTS **핸들러**
#        하나를 뺀 나머지가 같은지, 접근 로그 설정이 같은지 잰다. 문자열이 아니라 JSON 값의 등식이다.
#        (Caddy 는 같은 조건의 `header` 지시어 둘을 한 라우트의 핸들러 둘로 합친다 — 2026-10-22 실측.
#        그래서 빼는 단위는 라우트가 아니라 핸들러다.)
#   (S2) 차이는 선언한 것뿐이다 — 운영: TLS 앱 없음 · 자동 HTTPS 끔 · 프로토콜 h1 · HSTS 값 하나 ·
#        site 이름이 도메인 하나. 로컬: `tls internal` · HSTS 없음.
#   (S3) 운영 compose 의 해석 결과 — 프로젝트 이름이 개발 스택과 다르다 · host 포트를 여는 서비스는
#        proxy 하나 · 그 publish 는 `127.0.0.1` 하나 · proxy 는 운영 site 를 고른다 · **ml-serving 은
#        기본 기동**(profile 0, M16/16E D-1) · 모든 기동 서비스에 mem_limit · release 태그가 `local` 이 아니다.
#
# 종료 코드: 0 · 1 등식·단언 실패 · 2 판정 불가(도구·이미지 부재, 해석 실패).
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

PROXY_IMAGE="bidvector/proxy:local"
TEST_DOMAIN="bidvector.test"
TEST_PORT=28443
EXPECT_HSTS="max-age=86400"
DEV_PROJECT="bidvector-v2"
EXPECT_PROJECT="bidvector-v2-prod"

_die() { echo "prod-proxy-sites-check: $1" >&2; exit "${2:-1}"; }
FAILS=0
fail() { echo "  FAIL: $1" >&2; FAILS=$((FAILS + 1)); }

while [ "$#" -gt 0 ]; do
  case "$1" in
    --proxy-image) [ "$#" -ge 2 ] || _die "--proxy-image 값이 없다" 2; PROXY_IMAGE="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 2 ;;
  esac
done
for t in docker jq; do command -v "$t" >/dev/null 2>&1 || _die "$t 가 필요하다" 2; done
docker image inspect "$PROXY_IMAGE" >/dev/null 2>&1 || _die "proxy 이미지가 없다: $PROXY_IMAGE" 2

_adapt() {
  docker run --rm --security-opt no-new-privileges \
    -e BIDVECTOR_PROXY_DOMAIN="$TEST_DOMAIN" -e BIDVECTOR_PROXY_HTTPS_PORT="$TEST_PORT" \
    -e BIDVECTOR_PROXY_APP_UPSTREAM=app:1 -e BIDVECTOR_PROXY_WEB_UPSTREAM=web:2 \
    --entrypoint caddy "$PROXY_IMAGE" adapt --config "$1" --adapter caddyfile 2>/dev/null
}

echo "== (S1)(S2) site 등식 — 이미지 ${PROXY_IMAGE}"
local_json="$(_adapt /etc/caddy/Caddyfile)" || _die "로컬 site 를 adapt 하지 못했다" 2
prod_json="$(_adapt /etc/caddy/Caddyfile.prod)" || _die "운영 site 를 adapt 하지 못했다" 2
[ -n "$local_json" ] && [ -n "$prod_json" ] || _die "adapt 결과가 비었다" 2

# 서버가 정확히 하나, site 라우트가 정확히 하나여야 아래 경로가 뜻을 갖는다(양성 대조).
for which in local prod; do
  j="$([ "$which" = local ] && printf '%s' "$local_json" || printf '%s' "$prod_json")"
  [ "$(printf '%s' "$j" | jq '.apps.http.servers | length')" = "1" ] || _die "$which: 서버가 하나가 아니다(판정 불가)" 2
  [ "$(printf '%s' "$j" | jq '[.apps.http.servers[].routes[]] | length')" = "1" ] || _die "$which: site 라우트가 하나가 아니다(판정 불가)" 2
done

SUB='[.apps.http.servers[].routes[0].handle[] | select(.handler == "subroute") | .routes[]]'
HAS_HSTS='any(.. | objects; has("Strict-Transport-Security"))'
local_sub="$(printf '%s' "$local_json" | jq -c "$SUB")"
prod_sub_all="$(printf '%s' "$prod_json" | jq -c "$SUB")"
prod_sub="$(printf '%s' "$prod_sub_all" | jq -c "[.[] | .handle |= map(select(($HAS_HSTS) | not))]")"
[ "$(printf '%s' "$local_sub" | jq length)" -ge 4 ] || _die "로컬 하위 라우트가 4 개 미만이다 — 공유 본문을 읽지 못했다(판정 불가)" 2

if [ "$(printf '%s' "$local_sub" | jq -S .)" != "$(printf '%s' "$prod_sub" | jq -S .)" ]; then
  fail "공유 본문이 두 site 에서 다르다(운영의 HSTS 라우트를 뺀 하위 라우트 비교)"
fi
# 로그 — 서버 단위 로거 설정과 전역 로그 설정이 같다.
for sel in '.apps.http.servers[].logs' '.logging.logs'; do
  [ "$(printf '%s' "$local_json" | jq -S "$sel")" = "$(printf '%s' "$prod_json" | jq -S "$sel")" ] \
    || fail "접근 로그 설정이 두 site 에서 다르다: $sel"
done
[ "$(printf '%s' "$local_json" | jq '.logging.logs | length')" -ge 1 ] || fail "로그 설정이 비었다 — 헤더 삭제 필터가 없다"

# 운영의 HSTS 는 정확히 한 핸들러 · 값 하나.
hsts_handlers="$(printf '%s' "$prod_sub_all" | jq "[.[] | .handle[] | select($HAS_HSTS)] | length")"
[ "$hsts_handlers" = "1" ] || fail "운영 HSTS 핸들러가 정확히 1 개가 아니다: $hsts_handlers"
hsts_vals="$(printf '%s' "$prod_json" | jq -c '[.. | objects | select(has("Strict-Transport-Security")) | .["Strict-Transport-Security"]] | flatten')"
[ "$hsts_vals" = "[\"${EXPECT_HSTS}\"]" ] || fail "운영 HSTS 값이 기대와 다르다: $hsts_vals"
[ "$(printf '%s' "$local_json" | jq '[.. | objects | select(has("Strict-Transport-Security"))] | length')" = "0" ] \
  || fail "로컬 site 에 HSTS 가 있다"

# 운영 — TLS 를 다루지 않는다 · h1 · site 이름이 도메인 하나.
[ "$(printf '%s' "$prod_json" | jq '.apps.tls')" = "null" ] || fail "운영 site 에 TLS 앱이 있다"
[ "$(printf '%s' "$prod_json" | jq -c '.apps.http.servers[].automatic_https.disable')" = "true" ] || fail "운영 site 의 자동 HTTPS 가 꺼져 있지 않다"
[ "$(printf '%s' "$prod_json" | jq -c '.apps.http.servers[].protocols')" = '["h1"]' ] || fail "운영 site 의 프로토콜이 h1 하나가 아니다"
[ "$(printf '%s' "$prod_json" | jq -c '[.apps.http.servers[].routes[0].match[].host[]]')" = "[\"${TEST_DOMAIN}\"]" ] \
  || fail "운영 site 의 Host 일치가 도메인 하나가 아니다"
[ "$(printf '%s' "$prod_json" | jq -c '.apps.http.servers[].listen')" = "[\":${TEST_PORT}\"]" ] || fail "운영 site 의 리스너가 기대와 다르다"
# 로컬 — tls internal.
[ "$(printf '%s' "$local_json" | jq -c '[.apps.tls.automation.policies[]?.issuers[]?.module] | unique')" = '["internal"]' ] \
  || fail "로컬 site 의 발급자가 internal 하나가 아니다"
# 도메인이 비면 모든 Host 를 받는 쪽으로 열리지 않는다 — 기본값이 실재할 수 없는 이름이다.
empty_json="$(docker run --rm --security-opt no-new-privileges -e BIDVECTOR_PROXY_HTTPS_PORT="$TEST_PORT" \
  -e BIDVECTOR_PROXY_APP_UPSTREAM=app:1 -e BIDVECTOR_PROXY_WEB_UPSTREAM=web:2 \
  --entrypoint caddy "$PROXY_IMAGE" adapt --config /etc/caddy/Caddyfile.prod --adapter caddyfile 2>/dev/null)" \
  || _die "도메인 없는 운영 site 를 adapt 하지 못했다" 2
[ "$(printf '%s' "$empty_json" | jq -c '[.apps.http.servers[].routes[0].match[]?.host[]?]')" = '["domain-not-set.invalid"]' ] \
  || fail "도메인이 비었을 때 운영 site 가 실재할 수 없는 이름으로 닫히지 않는다"

echo "== (S3) 운영 compose 해석"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/prod-proxy-sites-check.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT
# 해석만 하므로 값은 형식만 맞는 자리값이다(자격 값 자리에도 의미 없는 문자열 — 어디에도 쓰이지 않는다).
envf="$WORK/prod.env"
while IFS= read -r line; do
  case "$line" in ''|'#'*) continue ;; esac
  key="${line%%=*}"
  case "$key" in
    *_PORT) val=28000 ;;
    *_MEM_LIMIT) val=64m ;;
    BIDVECTOR_PROXY_DOMAIN) val="$TEST_DOMAIN" ;;
    BIDVECTOR_RELEASE_TAG) val=check-only ;;
    # 값 꼴을 보는 술어가 있는 키는 그 꼴로 채운다(아래 설정 통로 등식이 그 술어들을 지난다).
    BIDVECTOR_APP_JAVA_TOOL_OPTIONS) val="-XX:MaxRAMPercentage=70" ;;
    *) val=placeholder ;;
  esac
  [ "$key" = BIDVECTOR_PROXY_HTTPS_PORT ] && val="$TEST_PORT"
  printf '%s=%s\n' "$key" "$val" >> "$envf"
done < docker/prod.env.template
# M16/16E(D-1) — 해석이 **하나**다. 앞 판은 `--profile ml` 을 더한 둘째 해석(`cfg_all`)을 두고 기동
# 서비스 축만 `cfg` 로 봤다. ml-serving 이 기본 기동이 된 지금 그 둘은 같은 값이고, 둘을 남겨 두면
# 「어느 해석에서 본 판정인가」가 아무것도 가르지 않으면서 자리마다 갈린다.
cfg="$("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$envf" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 2

# M16/16E 수정 r1 — **설정 통로 등식을 CI 로 들였다.** `_prod_config_surface_ok` 는 래퍼 여섯의
# preflight 전제인데 그 증인이 CI 밖이었다: `prod-guards-check.sh` 의 fixture 가 **같은 배열에서**
# 만들어져 배열과 compose 가 어긋나도 초록이다(16E 가 변이로 실측해 알려진 제한으로 등재했던 자리).
# 여기는 **해석된 운영 compose** 를 손에 들고 있으므로 그 등식을 둘 자리가 바로 이곳이다 — 키 집합
# 등식과 값 꼴 술어 **셋**(JVM 옵션 · shadow 켜기 리터럴 · 공개 신선도 켜기 리터럴)이 매 PR 에서
# 실측된다. 17M 이 셋째를 더했으므로 그 수를 여기서도 함께 옮긴다.
_prod_config_surface_ok "$cfg" || fail "$_PROD_SURFACE_ERR"
echo "  설정 통로: env 키 집합 ${#BIDVECTOR_PROD_SERVICE_ENV_KEYS[@]}개 등식 · 값 꼴 술어 셋"

# M16/16E 수정 r1 — **주소 리터럴의 운반 증인**(verifier M-2). 그 리터럴이 서빙에 실제로 닿는지를 재는
# 자리가 없었다: 포트를 바꿔치운 변이에서 CI 축이 **전부 초록**이었고(verifier 실측), 결과는 D-8 이
# 피하려던 바로 그 「조용한 전량 미가용」이다(run 은 서고 계수만 남는다).
#
# 문자열을 손으로 적어 비교하지 않는다 — **해석된 설정에서 기대값을 짓는다**. 그래서 어느 쪽 포트를
# 바꿔도(주소 쪽이든 서빙의 bind 쪽이든) 이 등식이 깨진다.
_shadow_addr="$(printf '%s' "$cfg" | jq -r '.services.app.environment.BIDVECTOR_ML_SHADOW_ADDRESS // empty')"
_shadow_host="${_shadow_addr%%:*}"
_shadow_port="${_shadow_addr##*:}"
if [ -z "$_shadow_addr" ] || [ "$_shadow_host" = "$_shadow_addr" ]; then
  fail "app 의 shadow 주소를 <서비스>:<포트> 꼴로 읽지 못했다: [${_shadow_addr}]"
else
  # ① 주소의 host 가 **이 compose 가 정의하는 서비스**여야 한다(지어낸 이름은 어디에도 닿지 않는다).
  [ "$(printf '%s' "$cfg" | jq -r --arg s "$_shadow_host" '.services | has($s)')" = "true" ] \
    || fail "shadow 주소의 host 가 이 compose 의 서비스가 아니다: ${_shadow_host}"
  # ② 포트가 **그 서비스가 실제로 bind 하는 포트**여야 한다.
  _ml_bind="$(printf '%s' "$cfg" | jq -r --arg s "$_shadow_host" '.services[$s].environment.ML_ENGINE_BIND // empty')"
  if [ -z "$_ml_bind" ]; then
    fail "${_shadow_host} 의 bind 주소를 읽지 못했다 — 포트 등식을 세울 수 없다"
  else
    [ "$_shadow_port" = "${_ml_bind##*:}" ] \
      || fail "shadow 주소의 포트가 ${_shadow_host} 의 bind 포트와 다르다: ${_shadow_port} ≠ ${_ml_bind##*:} — 그 호출은 어디에도 닿지 않고 run 이 전량 미가용으로 조용히 끝난다"
  fi
  # ③ 두 서비스가 **같은 망**에 있어야 한다(이름·포트가 맞아도 망이 갈리면 해석되지 않는다).
  # 망 선언이 없는 서비스는 compose 의 `default` 에 있다 — 그 기본을 술어에 넣는다.
  _net_shared="$(printf '%s' "$cfg" | jq -r --arg s "$_shadow_host" '
    ([ (.services.app.networks // {"default":null}) | keys[] ]) as $a
    | ([ (.services[$s].networks // {"default":null}) | keys[] ]) as $m
    | [ $a[] | select(IN($m[])) ] | length')"
  [ "${_net_shared:-0}" -ge 1 ] \
    || fail "app 과 ${_shadow_host} 가 같은 망에 없다 — 주소가 해석되지 않는다"
  echo "  shadow 주소 운반: host=${_shadow_host}(서비스 실재) · 포트 == bind 포트 · 공유 망 ${_net_shared}개"
fi

# **두 집합이 기동 서비스 전부를 덮는가**(수정 r1). 막는 집합과 보고 집합의 합집합이 해석된 기동
# 서비스 집합과 **같아야** 한다 — 새 서비스가 둘 어디에도 없으면 반입이 그것을 기다리지도, 보고하지도
# 않는다(조용한 사각). `prod-guards-check.sh` 는 두 배열의 성분만 보므로 이 등식의 자리는 여기다.
_svc_union="$(printf '%s\n' "${BIDVECTOR_PROD_BLOCKING_SERVICES[@]}" "${BIDVECTOR_PROD_REPORTING_SERVICES[@]}" | LC_ALL=C sort -u | tr '\n' ',' | sed 's/,$//')"
_svc_cfg="$(printf '%s' "$cfg" | jq -r '.services | keys | sort | join(",")')"
[ "$_svc_union" = "$_svc_cfg" ] \
  || fail "막는 집합 ∪ 보고 집합이 기동 서비스 집합과 다르다: [${_svc_union}] ≠ [${_svc_cfg}] — 둘 어디에도 없는 서비스는 반입이 기다리지도 보고하지도 않는다"

# **값 없는 통과 키가 없어야 한다.** compose 의 `environment` 에 `KEY:` 만 적으면 그 자리는 해석 결과에서
# null 이고, 컨테이너는 **셸 env 의 같은 이름 값을 그대로 받는다** — env 파일이 아니라 호출한 셸이 app
# 설정을 정하는 구멍이다(v L-1). 키 집합 등식(S-27)은 텍스트 술어라 이 꼴을 보지 못한다. 해석된 구조에서
# 센다. 양성 대조: 아래 계수가 전체 environment 항목 수보다 작아야 한다(0 과 「environment 가 없다」를 가른다).
env_items="$(printf '%s' "$cfg" | jq -r '[.services | to_entries[] | (.value.environment // {}) | to_entries[]] | length')"
[ "$env_items" -gt 0 ] || fail "해석된 environment 항목이 0 개다 — 양성 대조 실패(경로가 틀렸다)"
null_env="$(printf '%s' "$cfg" | jq -r '[.services | to_entries[] | . as $s | ($s.value.environment // {}) | to_entries[] | select(.value == null) | "\($s.key).\(.key)"] | join(" ")')"
null_n=0; [ -z "$null_env" ] || null_n="$(printf '%s' "$null_env" | wc -w)"
[ "$null_n" -eq 0 ] || fail "compose 의 environment 에 값 없는 통과 키가 있다: ${null_env} — 그 자리는 셸 env 가 그대로 실린다"
echo "  environment 항목 ${env_items} · 값 없는 통과 키 ${null_n}"

name="$(printf '%s' "$cfg" | jq -r .name)"
[ "$name" = "$EXPECT_PROJECT" ] || fail "프로젝트 이름이 $EXPECT_PROJECT 가 아니다: $name"
[ "$name" != "$DEV_PROJECT" ] || fail "운영 프로젝트 이름이 개발 스택과 같다 — 개발 레인의 down -v 가 운영 볼륨을 지운다"
services="$(printf '%s' "$cfg" | jq -r '.services | keys | sort | join(",")')"
[ "$services" = "app,ml-serving,postgres,proxy,web" ] || fail "기본 기동 서비스 집합이 기대와 다르다: $services"
# M16/16E(D-1) — **방향이 뒤집혔다.** 앞 판은 「ml-serving 이 ml profile 뒤에 있다」를 단언했다.
# 지금은 그 반대이고, 술어의 **자리**도 바꿨다.
#
# 처음 쓴 꼴(`cfg` 의 `.services["ml-serving"].profiles` 가 비었는가)은 **공허했다**(변이로 실측):
# profile 을 되살리면 그 서비스가 해석 결과에서 **사라지므로** 그 경로가 `// []` 를 타고 늘 통과한다.
# 붉은 것은 위 집합 등식 하나였고, 그 문면은 「집합이 다르다」라서 **왜** 빠졌는지를 말하지 않는다.
#
# `config --profiles` 는 **활성화와 무관하게 선언된** profile 을 낸다(변이에서 `ml` 한 줄 · 지금은
# 빈 출력 — 양쪽 실측). 그래서 이 축은 어느 서비스에 profile 이 붙어도 그 자리에서 붉다.
profiles_declared="$("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$envf" config --profiles 2>/dev/null | sed '/^[[:space:]]*$/d' | tr '\n' ' ')" \
  || _die "운영 compose 의 선언된 profile 목록을 읽지 못했다" 2
[ -z "${profiles_declared// /}" ] \
  || fail "운영 compose 에 선언된 profile 이 있다: [${profiles_declared}] — 기동 서비스가 profile 뒤로 가면 해석 결과에서 **사라져** 위 집합 등식이 「빠졌다」로만 말한다. ml-serving 은 기본 기동이어야 한다(평가 커밋 run 이 가격 경로를 이 서비스에 묻는다)"
published="$(printf '%s' "$cfg" | jq -r '[.services | to_entries[] | select((.value.ports // []) | length > 0) | .key] | sort | join(",")')"
[ "$published" = "proxy" ] || fail "host 포트를 여는 서비스가 proxy 하나가 아니다: [$published]"
ports="$(printf '%s' "$cfg" | jq -c '[.services.proxy.ports[] | {host_ip, published, target}]')"
[ "$ports" = "[{\"host_ip\":\"127.0.0.1\",\"published\":\"${TEST_PORT}\",\"target\":${TEST_PORT}}]" ] \
  || fail "proxy publish 가 루프백 하나가 아니다: $ports"
[ "$(printf '%s' "$cfg" | jq -c '.services.proxy.entrypoint')" = '["caddy","run","--config","/etc/caddy/Caddyfile.prod","--adapter","caddyfile"]' ] \
  || fail "proxy 가 운영 site 를 고르지 않는다"
nolimit="$(printf '%s' "$cfg" | jq -r '[.services | to_entries[] | select(.value.mem_limit == null) | .key] | join(",")')"
[ -z "$nolimit" ] || fail "mem_limit 이 없는 서비스: $nolimit"
local_tags="$(printf '%s' "$cfg" | jq -r '[.services[] | .image | select(endswith(":local"))] | join(",")')"
[ -z "$local_tags" ] || fail "운영 프로필이 :local 태그를 쓴다: $local_tags"
nonrestart="$(printf '%s' "$cfg" | jq -r '[.services | to_entries[] | select(.value.restart != "unless-stopped") | .key] | join(",")')"
[ -z "$nonrestart" ] || fail "재시작 정책이 없는 서비스: $nonrestart"
# 7F-local 망 분리를 물려받는다 — web 은 edge 하나, proxy 만 둘 다.
[ "$(printf '%s' "$cfg" | jq -r '.services.web.networks | keys | join(",")')" = "edge" ] || fail "web 이 edge 하나에만 붙어 있지 않다"
[ "$(printf '%s' "$cfg" | jq -r '.services.proxy.networks | keys | sort | join(",")')" = "default,edge" ] || fail "proxy 가 두 망에 붙어 있지 않다"

if [ "$FAILS" -gt 0 ]; then
  echo "prod-proxy-sites-check: FAIL ${FAILS}" >&2
  exit 1
fi
echo "prod-proxy-sites-check: OK — 하위 라우트 $(printf '%s' "$local_sub" | jq length)개 등식 · 운영 compose 단언"

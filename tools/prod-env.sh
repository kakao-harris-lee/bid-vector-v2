# M7/7F 본편 — 운영 프로필의 **compose 호출 단일 출처**. 실행 파일이 아니라 `source` 로 읽는 조각이다
# (`tools/local-tls-env.sh` 와 같은 형태 — 실행 비트를 주지 않는다).
#
# 로컬 조각과 달리 **값을 하나도 짓지 않는다**: 운영 값은 host 의 env 파일 하나가 주고(저장소 밖),
# 그 경로를 호출자가 `--env-file` 로 넘긴다. 여기서 자리값을 만들면 운영 env 파일에 없는 키가
# 조용히 채워져 「키 집합 등식」 preflight 가 공허해진다.
#
# 덧쓰기 순서가 두 자리로 갈리지 않게 파일 목록만 한 자리에 둔다. **반입·되돌림이 함께 보는 술어**도
# 여기 둔다(아래 `_prod_migrations`) — 두 스크립트가 같은 판단을 서로 다른 글자로 하면 한쪽만 고쳐지는
# 날이 온다.

_prod_env_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# **셸 env 가 `--env-file` 을 이긴다** — compose 보간의 우선순위다(v M-1 실측: env 파일이 38443 인데
# `BIDVECTOR_PROXY_HTTPS_PORT=18443` 을 내보낸 셸에서 preflight 가 18443 으로 통과했다).
# 가장 나쁜 꼴은 `tools/local-tls-env.sh` 를 source 한 셸에서 반입하는 것이다 — 그 조각이 같은 이름의
# 개발용 PG 자격을 `export` 하므로, 운영 DB 볼륨이 개발 자격으로 초기화될 수 있었다.
#
# 운영 값의 출처는 env 파일 **하나**여야 한다. 템플릿이 선언한 키를 여기서 비우고, 그 뒤 호출자가
# 명시적으로 내보내는 것(예: `prod-deploy.sh` 의 `BIDVECTOR_RELEASE_TAG`)만 의도된 덮어쓰기로 남긴다.
_prod_env_template="${_prod_env_root}/docker/prod.env.template"
if [ -r "$_prod_env_template" ]; then
  while IFS= read -r _k; do
    [ -n "$_k" ] || continue
    unset "$_k" 2>/dev/null || true
  done < <(grep -oE '^[A-Z_][A-Z0-9_]*=' "$_prod_env_template" | tr -d '=')
else
  echo "prod-env: 운영 env 템플릿을 읽지 못했다: ${_prod_env_template}(키 집합을 모르면 셸 값을 비울 수 없다)" >&2
  return 2 2>/dev/null || exit 2
fi
# **compose 자신의 변수도 비운다 — 이름을 열거하지 않고 접두로.** 템플릿 18키만 비우던 앞 판은
# `COMPOSE_PROJECT_NAME` 을 그대로 두었고, 그 변수는 compose 파일의 `name:` 을 이긴다. 개발 스택을
# 만지던 셸에서 반입하면 **다른 프로젝트의 빈 볼륨 위에 운영이 떴다**(v V-2 실측: `--project` 없이
# dry-run 이 「프로젝트 …-shadow · 데이터 볼륨이 없다」로 exit 0). 이름을 더 적는 처방은 같은 구멍을
# 다시 여므로 `COMPOSE_` 로 시작하는 것을 전부 비운다(`COMPOSE_FILE`·`COMPOSE_PROFILES`·
# `COMPOSE_ENV_FILES`·`COMPOSE_IGNORE_ORPHANS` …).
#
# **`GIT_*` 도 같은 축이다**(CR M-1 실측): `git -C <트리>` 는 `GIT_DIR` 을 **이기지 못한다** — 그 변수
# 하나면 아래 `_prod_git_sha_match` 의 HEAD 등식과 더티 검사가 **둘 다** 다른 저장소를 읽는다. git 이
# hook·`rebase --exec`·`bisect run` 안에서 스스로 내보내는 변수라 사고 경로도 가깝다. 역시 이름을
# 열거하지 않고 접두로 비운다(`GIT_DIR`·`GIT_WORK_TREE`·`GIT_INDEX_FILE`·`GIT_COMMON_DIR`·
# `GIT_OBJECT_DIRECTORY`·`GIT_CONFIG_*` …). source 한 **뒤에** 들어온 값은 `_prod_git` 이 막는다.
while IFS='=' read -r _k _; do
  case "$_k" in COMPOSE_*|GIT_*) unset "$_k" 2>/dev/null || true ;; esac
done < <(env)
# **데몬 선택 축도 닫는다**(M15/15R, S-8). `DOCKER_HOST`·`DOCKER_CONTEXT` 는 **이 조각을 source 하는 전부**
# (반입·되돌림·health·키 집합 검사·러너 셋)의 **모든 docker
# 호출**이 어느 데몬을 보는지를 환경 문자열 하나로 바꾼다. 오늘도 fail-closed 이긴 하다 — 남의 데몬에서는
# `_prod_images_match` 가 이미지를 못 찾아 `exit 3` 에서 선다. 그래도 §13.4 ①~⑤ 는 **운영자 셸에서 손으로**
# 미는 절차이고 그 셸이 다른 context 를 쥐고 있을 수 있는데, 그때 나오는 거절은 「데몬을 잘못 골랐다」는
# 이야기를 하지 않는다.
#
# **접두로 비우지 않는다** — `DOCKER_CONFIG`·`HOME` 은 **플러그인 탐색 축**이고 cr N-1 이 되살린 자리다
# (떨어뜨리면 compose 가 사용자 플러그인으로 깔린 host 에서 매 run 이 「통째로 버렸다」로 끝난다. docker 는
# `HOME` 이 없으면 `/etc/passwd` 로 되돌아가지 않는다).
#
# **그런데 데몬을 고르는 축은 둘이 아니라 셋이다**(M15/15R, v F6): 그 둘을 비워도 `DOCKER_CONFIG`(또는
# `HOME`) 아래 `config.json` 의 **`currentContext`** 가 남고, 그것이 `docker context use` 가 쓰는 바로 그
# 자리다 — 「운영자 셸이 다른 context 를 쥐고 있다」의 **가장 흔한 꼴**이 이것이다(실측: 버릴
# `DOCKER_CONFIG` 에 `currentContext` 를 세우면 두 변수를 비운 셸도 그 context 로 간다).
# 그래서 지우는 대신 **내장 `default` context 를 못박는다** — `DOCKER_CONTEXT` 는 `currentContext` 를
# 이기므로(같은 실측) 플러그인 탐색 축을 건드리지 않고 셋째 축이 닫힌다.
#
# **이 못박기는 운영자가 `docker context use` 로 고른 context 도 덮는다** — 앞 판(`unset`)과 base 에서는
# 그 선택이 살아 있었다. 운영 데몬이 `default` **밖**에만 있는 host(rootless 를 context 로 쓰는 배치)에서는
# 기본 소켓을 보게 되고, 그때 **멈추는 쪽과 틀린 답을 내는 쪽이 갈린다**(cr L-9): 이미지 등식
# (`_prod_images_match`)을 부르는 넷(반입·훑기·평가 커밋·relay. 되돌림은 반입의 preflight 로 전이)은
# `exit 3` 에서 서지만, **`prod-health.sh` 는 그 등식이 없어 다른 데몬의 상태를 건강 판정으로 낸다** —
# 멈추지 않고 틀린 답을 낸다. 오늘 영향은 0 이다(이 host 와 CI 러너는 두 변수 없이 `default` 로 돈다 —
# 실측). 등재된 제한 5 가 그 둘을 가른다.
unset DOCKER_HOST 2>/dev/null || true
export DOCKER_CONTEXT=default

BIDVECTOR_PROD_COMPOSE_FILES=(docker/compose.yaml docker/compose.local-tls.yaml docker/compose.prod.yaml)

# 프로젝트 이름을 **고정한다.** `-p` 는 `COMPOSE_PROJECT_NAME` 보다 우선이므로(실측), 위 unset 이
# 어떤 이유로 비껴가도 이 자리가 다시 막는다 — 겹을 둘로 둔다. 값은 짓지 않고 운영 덧쓰기의 `name:`
# 에서 읽는다(정본은 그 파일 하나다 — **마지막** 덧쓰기의 `name:` 이 이기므로 배열의 마지막 원소다).
# 호출자가 `--project` 를 주면 **뒤에 오는 `-p` 가 이긴다**.
BIDVECTOR_PROD_PROJECT="$(sed -n 's/^name:[[:space:]]*//p' "${_prod_env_root}/${BIDVECTOR_PROD_COMPOSE_FILES[-1]}" 2>/dev/null | head -n1)"
# **반입 트리의 자리**. 아래 `_prod_git_sha_match` 가 보는 저장소다 — cwd 에 기대지 않는다(호출자가
# 어디서 부르든 compose 파일을 읽는 트리는 이 조각이 있는 트리 하나다).
BIDVECTOR_PROD_REPO_ROOT="$_prod_env_root"
unset _k _prod_env_template _prod_env_root
if [ -z "$BIDVECTOR_PROD_PROJECT" ]; then
  echo "prod-env: 운영 compose 의 name: 을 읽지 못했다 — 프로젝트 이름을 고정할 수 없다" >&2
  return 2 2>/dev/null || exit 2
fi

# release 가 싣는 이미지 넷 — 반입·되돌림·훑기·release 가 **같은 집합**을 본다.
BIDVECTOR_PROD_SERVICES=(app web proxy ml-serving)

# ── 막는 집합과 보고하는 집합 ─────────────────────────────────────────────────
# M16/16E 수정 r1 — ml-serving 이 기본 기동이 되며 **반입 수렴 게이트**에 들어왔다. 그 서비스는
# 기록 축이고(평가 커밋 run 이 `run --rm --no-deps` 로 따로 묻는다) 사용자 경로가 아닌데,
# `up -d --wait` 가 서비스 목록 없이 불려 그 하나가 300초 안에 수렴하지 못하면 **반입 전체가
# exit 1** 이었다. 그러면 `current`·`pending` 이 옮겨지지 않아 **주기 러너 전부가 선다**
# (`끝나지 않은 반입이 있다` — 전제 실패 3). 즉 운영 compose 가 `depends_on` 을 거절한 사유
# (「기록 축의 장애가 운영 화면의 장애가 된다」)와 같은 사고가 **반입 수용 자리로** 들어와 있었다.
#
# 그래서 집합을 **둘로 가른다** — 막는 쪽은 사용자 경로(이 PR 전의 집합 그대로)이고, 기록 축은
# **띄우되 보고**다. 두 배열이 이 파일의 단일 출처이고 반입·헬스가 같은 것을 본다.
#
# 「알 수 없는 서비스가 떠 있다」 축은 **막는 쪽**이다 — 그것은 기록 축의 장애가 아니라 구성 사고다.
BIDVECTOR_PROD_BLOCKING_SERVICES=(app postgres proxy web)
BIDVECTOR_PROD_REPORTING_SERVICES=(ml-serving)

# <compose ps --format json 을 배열로 정규화한 JSON> → 0/1.
#   1 이면 `_PROD_HEALTH_ERRS` 에 **막는 축**의 사유(줄바꿈 구분)가 있다.
#   `_PROD_HEALTH_REPORT` 에는 **보고 축**의 한 줄이 있다(그 축이 정상이면 비어 있다) — 이 값은
#   종료 코드를 바꾸지 않는다. 호출자가 그것을 찍고 넘어간다.
#
# **왜 술어를 여기 두는가**: 반입(`prod-deploy.sh`)과 헬스(`prod-health.sh`)가 같은 판단을 서로 다른
# 글자로 하면 한쪽만 고쳐지는 날이 온다(이 파일 머리말의 그 사유). 「기록 축만 붉을 때 반입이
# 계속되는가」가 이 라운드의 하중이므로, 그 갈림을 **한 함수**에 둔다.
_prod_health_verdict() {
  local ps_json="$1" svc running health
  _PROD_HEALTH_ERRS=""
  _PROD_HEALTH_REPORT=""
  running="$(printf '%s' "$ps_json" | jq -r '[.[] | select(.State == "running") | .Service] | sort | join(" ")')" \
    || { _PROD_HEALTH_ERRS="compose ps 출력을 읽지 못했다"; return 1; }
  # 막는 집합 — 떠 있어야 하고 healthy 여야 한다.
  for svc in "${BIDVECTOR_PROD_BLOCKING_SERVICES[@]}"; do
    case " $running " in
      *" $svc "*) ;;
      *) _PROD_HEALTH_ERRS="${_PROD_HEALTH_ERRS}사용자 경로 서비스 ${svc} 가 떠 있지 않다"$'\n'; continue ;;
    esac
    health="$(printf '%s' "$ps_json" | jq -r --arg s "$svc" '[.[] | select(.Service == $s) | .Health] | join(",")')"
    [ "$health" = healthy ] \
      || _PROD_HEALTH_ERRS="${_PROD_HEALTH_ERRS}사용자 경로 서비스 ${svc} 가 (healthy) 가 아니다: ${health:-없음}"$'\n'
  done
  # 알 수 없는 서비스 — 막는 축이다(구성 사고).
  local known=" ${BIDVECTOR_PROD_BLOCKING_SERVICES[*]} ${BIDVECTOR_PROD_REPORTING_SERVICES[*]} "
  for svc in $running; do
    case "$known" in
      *" $svc "*) ;;
      *) _PROD_HEALTH_ERRS="${_PROD_HEALTH_ERRS}알 수 없는 서비스가 떠 있다: ${svc}"$'\n' ;;
    esac
  done
  # 보고 집합 — 붉히지 않고 한 줄로 말한다.
  for svc in "${BIDVECTOR_PROD_REPORTING_SERVICES[@]}"; do
    case " $running " in
      *" $svc "*)
        health="$(printf '%s' "$ps_json" | jq -r --arg s "$svc" '[.[] | select(.Service == $s) | .Health] | join(",")')"
        [ "$health" = healthy ] \
          || _PROD_HEALTH_REPORT="${_PROD_HEALTH_REPORT}기록 축 ${svc} 가 (healthy) 가 아니다: ${health:-없음} — 평가 run 은 --no-deps 라 서지만 shadow 기록이 쉰다(runbook §17)"$'\n' ;;
      *)
        _PROD_HEALTH_REPORT="${_PROD_HEALTH_REPORT}기록 축 ${svc} 가 떠 있지 않다 — 평가 run 은 --no-deps 라 서지만 shadow 기록이 쉰다(runbook §17)"$'\n' ;;
    esac
  done
  [ -z "$_PROD_HEALTH_ERRS" ] || return 1
  return 0
}

# compose 의 하한 — `!override` 와 `run --pull` 을 아는 판. 문턱이 반입에만 있던 앞 판은 **러너 단독
# 경로에 문턱이 없었고**, 내려앉은 host 에서 `--pull` 이 「알 수 없는 플래그」로 죽으면 그 종료 코드가
# 러너 자신의 「1 예외」와 섞여 journal 에서 앱 장애로 보였다(CR L-7 — V4-4 가 닫은 것과 같은 혼동 축).
BIDVECTOR_PROD_COMPOSE_MIN="2.24.0"

# 어긋나면 1 과 `_PROD_COMPOSE_VER_ERR`.
_prod_compose_version_ok() {
  local cv
  _PROD_COMPOSE_VER_ERR=""
  cv="$(docker compose version --short 2>/dev/null | sed 's/^v//')"
  if [ -z "$cv" ]; then
    _PROD_COMPOSE_VER_ERR="docker compose 판을 읽지 못했다"
    return 1
  fi
  if [ "$(printf '%s\n%s\n' "$BIDVECTOR_PROD_COMPOSE_MIN" "$cv" | sort -V | head -n1)" != "$BIDVECTOR_PROD_COMPOSE_MIN" ]; then
    _PROD_COMPOSE_VER_ERR="compose ${cv} < ${BIDVECTOR_PROD_COMPOSE_MIN} — !override 와 run --pull 을 모른다"
    return 1
  fi
  return 0
}

BIDVECTOR_PROD_COMPOSE=(docker compose)
for _f in "${BIDVECTOR_PROD_COMPOSE_FILES[@]}"; do
  BIDVECTOR_PROD_COMPOSE+=(-f "$_f")
done
BIDVECTOR_PROD_COMPOSE+=(-p "$BIDVECTOR_PROD_PROJECT")
unset _f

# **해석된 compose 가 컨테이너에 주는 env 키의 집합**(기동 서비스 **전부** — 반입·훑기가 쓰는 모양).
# M16/16E(D-1) 까지는 「ml 프로필 없이」였다 — ml-serving 이 그 프로필 뒤에 있어 해석 결과에 없었다.
# 지금은 기본 기동이라 그 서비스의 `ML_ENGINE_*` 일곱이 이 집합 안이고, app 쪽에 shadow 둘이 늘었다.
# 값이 아니라 **키**를 고정한다: 새 키가 compose 에 들어오면 preflight 가 멈추고, 사람이 「이것이 app
# 설정을 바꾸는 통로인가」를 한 번 본다. v V5-1 이 바로 그 축이었다 — `JAVA_TOOL_OPTIONS` 는 템플릿
# 키 집합 게이트를 통과하는 키인데 **내용은 아무도 보지 않았고**, 거기 넣은 `-D` 시스템 속성이 compose
# 가 준 env 를 이겨 app 이 가드와 다른 DB 에 붙었다. 통로 이름을 열거해 거부하면 새 이름 하나로 다시
# 열리므로 **표면 자체를 등식으로** 닫는다.
BIDVECTOR_PROD_SERVICE_ENV_KEYS=(
  app.BIDVECTOR_EVALUATION_CANDIDATECAP
  # M16/16E(D-1): 가격 경로 shadow. 주소는 운영 compose 의 리터럴(그 파일 머리말 ④)이고 켜기 여부만
  # 운영 env 파일에서 온다 — **둘 다 app 설정을 바꾸는 통로다**(그래서 이 등식 안이다). 앞의 둘이
  # 이 목록에 없으면 shadow 를 켠 첫 반입이 preflight 에서 멈춘다.
  app.BIDVECTOR_ML_SHADOW_ADDRESS
  app.BIDVECTOR_ML_SHADOW_ENABLED
  # M17/17M · Codex r1 ①: 공개 신선도 투영의 켜기. 운영 compose 의 **리터럴**이고(16E 와 같은 사유
  # 셋) app 설정을 바꾸는 통로라 이 등식 안이다.
  app.BIDVECTOR_PUBLICFRESHNESS_ENABLED
  app.BIDVECTOR_PERSISTENCE_CREDENTIAL
  app.BIDVECTOR_PERSISTENCE_JDBCURL
  app.BIDVECTOR_PERSISTENCE_USERNAME
  # M9/ops-migrations(V28): 실행 행에 찍는 릴리스 식별자. 값은 반입 스크립트가 스스로 내보내는
  # `BIDVECTOR_RELEASE_TAG` 이고(compose.yaml) 운영 env 파일에서 오지 않는다 — app 설정을 바꾸는 통로가
  # 아니다. 2026-11-21 첫 반입에서 이 목록에 빠진 것이 드러났다.
  app.BIDVECTOR_RELEASE_SHA
  app.JAVA_TOOL_OPTIONS
  app.MANAGEMENT_SERVER_PORT
  app.OPERATOR_CREDENTIAL_VALUE
  app.SERVER_PORT
  # M16/16E(D-1): ml-serving 이 기본 기동이 되며 들어온 일곱. 전부 `compose.yaml` 의 리터럴이고
  # 운영 env 파일에서 오지 않는다 — 다섯은 이미지에 구워진 정책 파일 경로, 하나는 bind 주소,
  # 하나는 job 산출물 루트다. `ML_ENGINE_CODE_VERSION` 의 값이 운영에서도 `6c-local` 인 것은
  # 알려진 제한이다(16E evidence — 거동·기록 영향 0 임을 실측하고 값을 고치지 않았다).
  ml-serving.ML_ENGINE_ARTIFACT_OUT_DIR
  ml-serving.ML_ENGINE_BIND
  ml-serving.ML_ENGINE_CODE_VERSION
  ml-serving.ML_ENGINE_EVALUATION_POLICY
  ml-serving.ML_ENGINE_INFERENCE_POLICY
  ml-serving.ML_ENGINE_SERVING_POLICY
  ml-serving.ML_ENGINE_TRAINING_POLICY
  postgres.POSTGRES_DB
  postgres.POSTGRES_PASSWORD
  postgres.POSTGRES_USER
  proxy.BIDVECTOR_PROXY_APP_UPSTREAM
  proxy.BIDVECTOR_PROXY_DOMAIN
  proxy.BIDVECTOR_PROXY_HTTPS_PORT
  proxy.BIDVECTOR_PROXY_WEB_UPSTREAM
  web.BIDVECTOR_WEB_PORT
)

# app 의 JVM 옵션 문자열 — **허용 형태 하나**다(거부 목록이 아니다). runbook 「메모리」 표가 쓰는
# 그 형태이고, 그 밖의 무엇도 받지 않는다.
#
# **「유일한 통로」가 아니다**(cr r1 B-M1 — 전칭을 사실에 맞게 고쳤다). 이 키는 **해석된 compose 가
# 나르는** 통로이고 `_prod_config_surface_ok` 가 그것을 키 집합 등식으로 닫는다. 그런데 일회 run 은
# `docker compose run -e …` 로 **그 밖의 통로**를 열 수 있고 `config` 출력에는 보이지 않는다 — 개찰
# 승격 래퍼가 `-e JDK_JAVA_OPTIONS=-Xmx<크기>` 로 그 자리를 쓴다. 그 통로를 닫는 것은 이 함수가 아니라
# **일회 run 의 `-e` 키 집합 등식**(`tools/prod-guards-check.sh`)과 그 값의 꼴 검사(`_mem_mb`)다.
# 상시 서비스의 통로는 여전히 이 키 하나다.
_prod_jvm_options_ok() {
  # **처방과 같은 폭이다**(cr r4 R4-3). 앞 판(`([0-9]{1,2}|100)(\.[0-9]+)?`)은 `0`·`00`·**`100.5`**
  # 를 받았다 — 마지막은 JVM 이 기동에서 거부하는 값인데 거절 문면은 「그 형태 하나만 받는다」로
  # **처방 등식**을 주장했다. 백분율은 1..100 이고 100 의 소수부는 0 뿐이다. 위협 모델(`-D` 주입)은
  # 앞 판에서도 닫혀 있었다(이 꼴에 그 자리가 없다) — 좁히는 것은 **문면이 참이 되게** 하는 쪽이다.
  [[ "${1:-}" =~ ^-XX:MaxRAMPercentage=([1-9][0-9]?(\.[0-9]+)?|100(\.0+)?)$ ]]
}

# <해석된 config json> → app 설정 통로가 기대대로인가. 어긋나면 1 과 `_PROD_SURFACE_ERR`.
# **값은 문면에 옮기지 않는다** — 이 키에 자격을 실을 수 있다.
_prod_config_surface_ok() {
  local cfg="$1" got want
  _PROD_SURFACE_ERR=""
  got="$(printf '%s' "$cfg" | jq -r '.services | to_entries[] | .key as $s | (.value.environment // {} | keys[]) | "\($s).\(.)"' | sort)"
  want="$(printf '%s\n' "${BIDVECTOR_PROD_SERVICE_ENV_KEYS[@]}" | sort)"
  if [ "$got" != "$want" ]; then
    _PROD_SURFACE_ERR="해석된 compose 의 서비스 env 키 집합이 고정 목록과 다르다 — 더해짐[$(comm -23 <(printf '%s\n' "$got") <(printf '%s\n' "$want") | tr '\n' ' ')] 빠짐[$(comm -13 <(printf '%s\n' "$got") <(printf '%s\n' "$want") | tr '\n' ' ')]. 새 키가 app 설정을 바꾸는 통로인지 보고 tools/prod-env.sh 의 목록을 갱신한다"
    return 1
  fi
  # M16/16E 수정 r1 — shadow 켜기는 **운영 compose 의 리터럴**이고 운영 env 파일이 주지 않는다.
  # 그래서 이 자리에서 「그 리터럴이 아직 `true` 인가」를 잰다. 꼴 검사가 아니라 **값 등식**인 사유:
  # 배선 조건이 `havingValue = "true"` 하나라 `true` 가 아닌 어떤 값도 **조용한 꺼짐**이고, 그 값은
  # 운영자가 고르는 것이 아니므로 「false 도 받는다」로 넓힐 이유가 없다. 끄는 길은 env 가 아니라
  # PR 이다(D-1) — 그 PR 이 이 줄을 함께 지나므로 게이트가 그 결정을 보게 된다.
  # **값도 본다**(수정 라운드 3 · Codex r2 high). 앞 판은 키 집합과 shadow 리터럴만 봤고, 아래 머리말이
  # 「허용 형태 하나로 묶었다」고 적은 그 검사(`_prod_jvm_options_ok`)는 **아무도 부르지 않는 함수**였다
  # (실측: 호출부 0). 이 키는 해석된 compose 가 운영 env 파일에서 받아 나르므로, 그 통로로 `-D…` 가
  # 들어오면 JDK 가 요청 URL 을 stderr 에 찍고 그 URL 은 자격을 싣는다(§13.3 과 같은 축). 이 자리에
  # 세우면 **이 함수를 지나는 래퍼 전부**가 함께 얻는다 — 사본을 네 자리에 두지 않는다.
  if ! _prod_jvm_options_ok "$(printf '%s' "$cfg" | jq -r '.services.app.environment.JAVA_TOOL_OPTIONS // empty')"; then
    _PROD_SURFACE_ERR="해석된 compose 의 app JVM 옵션이 허용 형태가 아니다 — **값은 옮기지 않는다**(이 키에 자격을 실을 수 있다). 받는 것은 runbook 「메모리」 표의 그 꼴 하나다: -XX:MaxRAMPercentage= 뒤에 1..100 의 백분율(100 의 소수부는 0 뿐)이고 그 밖의 글자가 붙지 않는다 — 그 꼴에는 -D 가 들어갈 자리가 없다"
    return 1
  fi
  if [ "$(printf '%s' "$cfg" | jq -r '.services.app.environment.BIDVECTOR_ML_SHADOW_ENABLED // empty')" != "true" ]; then
    _PROD_SURFACE_ERR="app 의 shadow 켜기 리터럴이 'true' 가 아니다 — 배선 조건이 리터럴 true 하나라 그 밖의 값은 **조용히 꺼진 채** 뜬다(기동은 정상이고 기록만 쉰다). 끄려면 운영 compose 를 고치는 PR 로 하고 그 PR 이 이 단언도 함께 고친다(16E D-1)"
    return 1
  fi
  # M17/17M · Codex r1 ① — 공개 신선도 투영의 켜기. **지금의 계약은 켜짐**이다(2026-12-07): 그 앞에
  # 서야 하는 host nginx 의 요청 상한이 운영 host 의 활성 설정에 섰고 실제로 끊는 것까지 확인된 뒤에
  # 이 값이 옮겨졌다. **끄는 길은 운영 env 가 아니라 운영 compose 를 되돌리는 PR** 이고, 그 PR 이 이
  # 단언도 함께 `false` 로 **옮긴다**(지우지 않는다 — 지우면 이 값이 다시 아무도 보지 않는 자리가
  # 되고, 운영 compose 쪽은 지워도 앞 조립 파일의 값이 남아 닫히지도 않는다).
  #
  # **이 단언은 바인딩보다 좁다 — 일부러 그렇다**(vr r1 L-1). 위 shadow 축은 `havingValue` 라 리터럴
  # 아닌 값이 전부 **조용한 꺼짐**이지만, 이 키는 Boolean 바인딩이라 갈래가 **넷**이다(변환기의
  # 바이트코드로 읽었다 — 값을 다듬고 대소문자를 가리지 않는다): `1`·`yes`·`on`·`true` 는 **켜짐**,
  # `0`·`no`·`off`·`false` 는 **꺼짐**, **빈 값(또는 공백뿐)은 변환기가 `null` 을 낸다**, 그 밖(오타)은
  # 변환기가 예외를 던져 **기동 실패**다. 빈 값에서 바인딩이 생성자 기본값(꺼짐)으로 떨어지는지는
  # **이 slice 가 재지 않았다** — 기존 test 에 그 경우가 없다. 이 값은 운영자가 고르는 것이 아니라
  # 저장소가 쓰는 리터럴이므로 **철자 하나**만 받는다 — 그래서 단언이 통과하면 앱은 반드시 켜짐이고
  # (통과 집합 ⊂ 켜짐 집합) 네 갈래 가운데 어느 쪽이든 받지 않으므로 그 미지가 거동에 닿지 않는다.
  # 철자를 바꾸는 PR 은 여기서 선다. runbook §9.7.
  if [ "$(printf '%s' "$cfg" | jq -r '.services.app.environment.BIDVECTOR_PUBLICFRESHNESS_ENABLED // empty')" != "true" ]; then
    _PROD_SURFACE_ERR="app 의 공개 신선도 켜기 리터럴이 'true' 가 아니다 — 이 단언은 Boolean 바인딩보다 좁다(일부러 그렇다: 켜는 철자 하나만 받는다). 받지 않은 값이 앱에서 무엇이 되는지는 갈린다 — 켜짐(1·yes·on·true)이거나 꺼짐(0·no·off·false)이거나, 빈 값이면 변환기가 null 을 내거나(그 뒤 갈래는 재지 않았다), 그 밖이면 기동 실패다. 끄려면 운영 compose 의 그 줄을 지우지 말고 값을 'false' 로 바꾸는 PR 로 하고, 그 PR 이 이 단언도 함께 옮긴다(17M · runbook §9.7)"
    return 1
  fi
  return 0
}

# JDK HttpClient 의 **내부 로그 속성 둘**(M15/15Q). 켜면 JDK 자신이 요청 URL 을 stderr 로 찍고, 이
# 저장소의 바깥 호출은 자격을 **URL 에** 싣는다(Telegram 봇 자격은 경로에 · 조달청 서비스 키는 질의
# 문자열에). 그래서 운영의 일회 러너에서 이 둘은 **금지**다 — 이름은 `app` 의 `HttpClientLogProperty`
# 와 같은 쌍이고, 러너 자신도 `RefusedHttpClientLogging` 으로 기동을 거부한다(runbook §13.3·§13.6).
#
# 래퍼가 **먼저** 끊는 이유: 기동 거부는 종료 1 이라 러너의 「예외」와 같은 값이다. 전제 실패(3)로
# 가르면 journal 에서 둘이 구별된다 — 훑기가 손상된 `current` 를 앞에서 끊는 것과 같은 축이다.
#
# compose 축은 여기 없다 — `_prod_config_surface_ok` 가 `app.JAVA_TOOL_OPTIONS` 의 **값을**
# `_prod_jvm_options_ok` 로 묶는다(그 형태에는 `-D` 가 들어갈 자리가 없다). 겹을 두 자리에 두지 않는다.
# **그 호출이 수정 라운드 3 에 생겼다**(Codex r2 high) — 그전까지 이 문장은 거짓이었다: 허용 형태
# 검사는 정의만 있고 호출부가 0 이었고, 표면 검사는 키 집합과 shadow 리터럴만 봤다.
BIDVECTOR_PROD_HTTPCLIENT_LOG_PROPS=(jdk.httpclient.HttpClient.log jdk.internal.httpclient.debug)

# 이 프로세스의 JVM 옵션 통로 셋에 그 속성이 있는가. 있으면 1 과 `_PROD_HTTPCLIENT_LOG_ERR`.
# **판정은 존재만 본다** — `=false`·빈 값처럼 JDK 가 실제로는 아무것도 찍지 않는 값도 거절이다
# (값마다 JDK 의 해석을 흉내 내지 않는 쪽이 fail-closed 다, runbook §13.3).
_prod_jvm_env_log_free() {
  local v p
  _PROD_HTTPCLIENT_LOG_ERR=""
  for v in JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS; do
    for p in "${BIDVECTOR_PROD_HTTPCLIENT_LOG_PROPS[@]}"; do
      case "${!v:-}" in
        *"$p"*)
          _PROD_HTTPCLIENT_LOG_ERR="이 프로세스의 ${v} 에 JDK HttpClient 내부 로그 속성이 지정돼 있다(${p}) — 켜면 요청 URL 이 stderr 로 나가고 그 URL 은 자격을 싣는다. 값이 false·빈 값이어도 거절이다(판정은 존재만 본다). 그 속성을 지운 뒤 다시"
          return 1 ;;
      esac
    done
  done
  return 0
}

# <파일> → 그 파일에 그 속성이 있는가. 있으면 1 과 `_PROD_HTTPCLIENT_LOG_ERR`.
# **파일 내용은 어느 출력으로도 건너오지 않는다**(`grep -q`) — 이 자리에 오는 파일은 자격을 담는다.
_prod_httpclient_log_free_file() {
  local f="$1" p
  _PROD_HTTPCLIENT_LOG_ERR=""
  for p in "${BIDVECTOR_PROD_HTTPCLIENT_LOG_PROPS[@]}"; do
    if grep -qF -- "$p" "$f" 2>/dev/null; then
      _PROD_HTTPCLIENT_LOG_ERR="${f} 에 JDK HttpClient 내부 로그 속성이 있다(${p}) — runbook §13.3 이 금지한다. 그 줄을 지운다(문면은 줄 내용을 옮기지 않는다)"
      return 1
    fi
  done
  return 0
}

# release 태그의 모양 — `tools/prod-release.sh` 가 만들 수 있는 집합과 같다. 상태 파일에서 읽은 값을
# 경로·이미지 참조로 쓰기 전에 이것으로 거른다. 손상된 `current` 가 **compose 의 이미지 조회까지**
# 흘러가 거기서 exit 1 로 끝나던 길을 앞에서 끊는다(v V4-4 — 러너 자신의 「예외(1)」와 구별되지 않았다).
_prod_valid_tag() {
  [[ "${1:-}" =~ ^[a-z0-9][a-z0-9._-]{0,62}$ ]] && [ "$1" != local ]
}

# <manifest 경로> <태그> → 이미지 넷의 **현재 태그 ID 가 manifest 와 같은가.** 다르면 1 과 함께
# `_PROD_IMAGE_ERR` 에 사유를 둔다(종료 코드는 호출자마다 다르므로 끊는 것은 호출자가 한다).
#
# 반입 preflight 에만 있던 앞 판은 **주기 러너가 이 불변식을 거치지 않았다** — 누가 태그를 옮기면
# 반입은 멈추는데 러너는 옮겨진 이미지를 운영 DB 자격과 함께 띄웠다(v V4-2 실측).
_prod_images_match() {
  local man="$1" tag="$2" svc want have
  _PROD_IMAGE_ERR=""
  for svc in "${BIDVECTOR_PROD_SERVICES[@]}"; do
    # 매치 0 을 실패로 올리지 않는다 — 그러면 아래 「ID 가 없다」 문면에 닿지 못하고 조용히 죽는다.
    want="$({ grep -E "^image\.${svc}=" "$man" || true; } | cut -d= -f2-)"
    if [ -z "$want" ]; then
      _PROD_IMAGE_ERR="manifest 에 ${svc} 이미지 ID 가 없다: ${man}"
      return 1
    fi
    have="$(docker image inspect "bidvector/${svc}:${tag}" --format '{{.Id}}' 2>/dev/null || true)"
    if [ "$have" != "$want" ]; then
      _PROD_IMAGE_ERR="bidvector/${svc}:${tag} 의 ID 가 manifest 와 다르다(없거나 태그가 옮겨졌다)"
      return 1
    fi
  done
  # 통과를 루프 마지막 `if` 의 암묵 반환에 맡기지 않는다 — 루프 끝에 0 이 아닐 수 있는 명령이 하나
  # 들어오면 함수가 **조용히 1** 이 되고 `_PROD_IMAGE_ERR` 는 빈 채라, 호출자가 사유 없는 거절을 찍는다.
  return 0
}

# <manifest 경로> → **지금 반입 트리가 그 release 를 만든 커밋인가.** 다르면 1 과 함께
# `_PROD_GIT_SHA_ERR` 에 사유를 둔다(종료 코드는 호출자마다 다르다 — 반입 1 · 되돌림 2 · 러너 3).
#
# 이미지 ID 등식(`_prod_images_match`)이 묶는 것은 **이미지 바이트**뿐이다. compose 파일 셋·프로필·
# 포트·볼륨 이름·`mem_limit`·헬스체크·그리고 이 스크립트들 자신은 **이 checkout 에서** 읽히므로,
# 다른 커밋의 트리에서 반입하면 「release 의 이미지」가 「다른 커밋의 배선」으로 뜬다. 주기 러너는
# 더 멀다 — 타이머가 도는 동안 누가 트리를 옮기면 그 뒤의 모든 run 이 옮겨진 배선으로 돈다
# (러너는 사본이 아니라 저장소에서 직접 돈다, runbook §9.1).
#
# 더티 판정은 `tools/prod-release.sh` 와 **같은 규칙**이다(`--untracked-files=no`) — 그래서 같은 한계를
# 물려받는다: 추적되지 않는 파일은 세지 않는다(CR L-10).

# 반입 트리의 git — **`GIT_*` 를 비운 채** 부른다. 위 source 시점의 unset 과 **겹 둘**이다: 이 조각을
# 읽은 뒤에 누가 `GIT_DIR` 을 내보내도(hook·`rebase --exec`·`bisect run` 안이 그런 자리다) 술어가
# 다른 저장소를 읽지 않는다. 이름을 열거하지 않고 접두로 비운다 — 열거하는 처방은 같은 구멍을 다시 연다.
_prod_git() {
  (
    local _gk
    while IFS='=' read -r _gk _; do
      case "$_gk" in GIT_*) unset "$_gk" 2>/dev/null || true ;; esac
    done < <(env)
    git -C "$BIDVECTOR_PROD_REPO_ROOT" "$@"
  )
}

_prod_git_sha_match() {
  local man="$1" want have dirty
  _PROD_GIT_SHA_ERR=""
  # 매치 0 을 실패로 올리지 않는다 — 그러면 아래 「git_sha 가 없다」 문면에 닿지 못한다.
  want="$({ grep -E '^git_sha=' "$man" || true; } | cut -d= -f2-)"
  if [ -z "$want" ]; then
    _PROD_GIT_SHA_ERR="manifest 에 git_sha 가 없다: ${man}"
    return 1
  fi
  have="$(_prod_git rev-parse HEAD 2>/dev/null || true)"
  if [ -z "$have" ]; then
    _PROD_GIT_SHA_ERR="반입 트리의 커밋을 읽지 못했다(${BIDVECTOR_PROD_REPO_ROOT} — git 이 없거나 저장소가 아니다)"
    return 1
  fi
  if [ "$have" != "$want" ]; then
    _PROD_GIT_SHA_ERR="반입 트리가 이 release 를 만든 커밋이 아니다(HEAD ${have:0:12} ≠ manifest ${want:0:12}) — compose 배선과 이 스크립트들은 트리에서 읽힌다. 'git -C ${BIDVECTOR_PROD_REPO_ROOT} checkout ${want}' 뒤에 다시 돌린다"
    return 1
  fi
  dirty="$(_prod_git status --porcelain --untracked-files=no 2>/dev/null)" || {
    _PROD_GIT_SHA_ERR="반입 트리의 상태를 읽지 못했다(${BIDVECTOR_PROD_REPO_ROOT})"
    return 1
  }
  if [ -n "$dirty" ]; then
    _PROD_GIT_SHA_ERR="반입 트리의 추적 파일에 커밋되지 않은 변경이 $(printf '%s\n' "$dirty" | grep -c '')개 있다 — release 를 만든 커밋 그대로여야 한다(git status --porcelain --untracked-files=no)"
    return 1
  fi
  return 0
}

# <프로젝트 이름> → 그 프로젝트의 **일회(one-off) app 컨테이너 잔존이 0 인가.** 남아 있으면 1 과
# `_PROD_ONEOFF_ERR`(이름 목록은 `_PROD_ONEOFF_NAMES`).
#
# 일회 컨테이너는 `compose run --rm` 이 끝날 때 지워진다. 그런데 러너가 **신호로** 끝나면
# (systemd 의 `TimeoutStartSec` 상한 — runbook §9.2) `--rm` 이 돌지 못하고 **운영 DB 자격을 받은
# 컨테이너가 남는다.** 다음 run 이 그것을 보지 않으면 잔존이 아무 때나 쌓이고, 남은 컨테이너가
# 떠 있으면 그 안의 러너가 다음 run 과 같은 DB 를 동시에 쓴다.
#
# 판정 축은 **둘의 합집합**이다 — ⓐ compose 의 `oneoff` 라벨 ⓑ 이름 `<프로젝트>-app-run-…`.
# 교집합으로 두면 compose 의 라벨 값 표기나 이름 규칙 한쪽이 바뀌는 날 술어가 **조용히 0** 이 된다
# (「안 돌린 게이트」와 같은 값). 조회 자체가 실패하면 0 으로 읽지 않고 거절한다.
_prod_oneoff_residue() {
  local proj="$1" out name oneoff
  _PROD_ONEOFF_ERR=""; _PROD_ONEOFF_NAMES=""
  out="$(docker ps -a \
      --filter "label=com.docker.compose.project=${proj}" \
      --filter "label=com.docker.compose.service=app" \
      --format '{{.Names}}|{{.Label "com.docker.compose.oneoff"}}' 2>/dev/null)" || {
    _PROD_ONEOFF_ERR="프로젝트 ${proj} 의 일회 컨테이너 잔존을 세지 못했다(docker ps 실패) — 판정 불가"
    return 1
  }
  while IFS='|' read -r name oneoff; do
    [ -n "$name" ] || continue
    case "$oneoff" in
      [Tt]rue) ;;
      *) case "$name" in "${proj}-app-run-"*) ;; *) continue ;; esac ;;
    esac
    _PROD_ONEOFF_NAMES="${_PROD_ONEOFF_NAMES}${name} "
  done < <(printf '%s\n' "$out")
  if [ -n "$_PROD_ONEOFF_NAMES" ]; then
    _PROD_ONEOFF_ERR="프로젝트 ${proj} 에 지난 run 의 일회 컨테이너가 남아 있다: ${_PROD_ONEOFF_NAMES}— 신호로 끝났거나 docker 가 치우지 못했다. 'docker logs <이름>' 으로 그 run 을 보고 'docker rm -f <이름>' 으로 치운 뒤 다시 돌린다(runbook §9.4)"
    return 1
  fi
  return 0
}

# <compose argv…> → 해석된 compose 의 **표면 검사 + 프로젝트 이름**. 성공 시 0 과
# `_PROD_RESOLVED_PROJECT`, 어긋나면 1(해석 실패) · 2(표면 어긋남 — `_PROD_SURFACE_ERR`) · 3(이름 없음).
#
# **이 함수가 존재하는 이유는 추적 억제다**(수정 라운드 3 · Codex r2 high). 해석된 JSON 은 운영 env 가
# 준 값(DB 비밀값·운영자 자격)을 치환된 채 담고, 그 변수 할당은 xtrace 아래에서 값 전체를 찍는다.
# `local -` 가 옵션을 함수 지역으로 만들어 **이 구간만** 비고 호출자의 추적은 그대로 남는다(둘째 env
# 파일 해석에 쓴 그 수법 — `_prod_second_env_parsed_keys`). 명령 치환(`$(…)`)으로 감싸지 않는 이유는
# 그것이 서브셸이라 `_PROD_SURFACE_ERR` 가 호출자에게 돌아오지 않기 때문이다.
#
# JSON 은 이 함수 밖으로 **나가지 않는다** — 돌려주는 것은 이름 하나다.
_prod_resolved_project() {
  local - cfg proj
  set +x
  _PROD_RESOLVED_PROJECT=""
  _PROD_RESOLVED_PGUSER=""
  _PROD_RESOLVED_PGDB=""
  _PROD_RESOLVED_APP_JDBC=""
  cfg="$("$@" config --format json 2>/dev/null)" || return 1
  _prod_config_surface_ok "$cfg" || return 2
  proj="$(printf '%s' "$cfg" | jq -r .name)"
  if [ -z "$proj" ] || [ "$proj" = null ]; then
    return 3
  fi
  _PROD_RESOLVED_PROJECT="$proj"
  # **DB 사용자·이름도 이 해석에서 나온다**(라운드 4 · Codex r3 high ②). 요건 행 처분이 그 둘을
  # 호출자 셸의 `docker compose config` 로 따로 읽으면, `COMPOSE_PROJECT_NAME`·`DOCKER_CONTEXT` 가
  # 살아 있는 환경에서 해석이 **성공하면서** 다른 프로젝트의 DB 를 가리킨다. 비밀값은 나가지
  # 않는다 — 돌려주는 것은 사용자·DB 이름 둘이고 비밀번호는 이 함수 안에서 끝난다(위 KDoc).
  _PROD_RESOLVED_PGUSER="$(printf '%s' "$cfg" | jq -r '.services.postgres.environment.POSTGRES_USER')"
  _PROD_RESOLVED_PGDB="$(printf '%s' "$cfg" | jq -r '.services.postgres.environment.POSTGRES_DB')"
  # **app 이 붙는 DB 도 같은 해석에서 나온다**(라운드 5 · Codex r4 high ②). 그 둘로 질의하는 쪽은
  # 「지울 DB 가 수집 앱이 쓰는 DB 인가」를 대조해야 하고, 그 값을 호출부가 자기 `config` 로 다시
  # 읽으면 위 KDoc 의 환경 우회가 그 자리에서 다시 열린다.
  #
  # **자격 키는 내지 않는다**(`BIDVECTOR_PERSISTENCE_CREDENTIAL` 은 이 함수 밖으로 나가지 않는다).
  # 다만 **이 URL 자체에 자격이 실릴 수 있다** — `//사용자:암호@호스트` 와 질의 매개변수 두 자리다
  # (cr r6 R6-6). 대조가 존재하는 이유가 「값이 기대와 다를 수 있다」이므로 그런 값도 가림 구간
  # **밖**의 전역으로 나간다: 읽는 쪽은 문면에 실을 때 그 두 자리를 **가리고**(요건 행 처분의 거절
  # 줄), 추적(`bash -x`)에 보이는 자리는 `OPEN-17I-CONFIG-JSON-CREDENTIALS-IN-XTRACE` 와 **같은
  # 계열**이다(막는 것은 「운영 절차에 `bash -x` 가 없다」는 가드 단언 하나다).
  _PROD_RESOLVED_APP_JDBC="$(printf '%s' "$cfg" | jq -r '.services.app.environment.BIDVECTOR_PERSISTENCE_JDBCURL')"
  return 0
}

# <state> <project override> <env file> <locked project> → release·compose·프로젝트 전제를 검증한다.
# 성공 시 `_PROD_RELEASE_REL`·`_PROD_RELEASE_COMPOSE`·`_PROD_RELEASE_PROJECT` 를 채운다.
_prod_release_context() {
  local state="$1" project_override="$2" envf="$3" locked_project="$4"
  local current pending man proj
  _PROD_RELEASE_ERR=""

  current="$(cat "$state/current" 2>/dev/null || true)"
  if [ -z "$current" ]; then
    _PROD_RELEASE_ERR="반입 기록이 없다($state/current) — 반입 전에는 수집할 스택이 없다"
    return 1
  fi
  if ! _prod_valid_tag "$current"; then
    _PROD_RELEASE_ERR="반입 기록이 release 태그 모양이 아니다($state/current) — 손상됐다. 반입 기록을 먼저 본다"
    return 1
  fi

  pending="$(cat "$state/pending" 2>/dev/null || true)"
  if [ -n "$pending" ] && [ "$pending" != "$current" ]; then
    _PROD_RELEASE_ERR="끝나지 않은 반입이 있다(pending=${pending} · current=${current}) — 먼저 되돌리거나 반입을 마친다(runbook 「되돌림 — 반입이 실패했을 때」)"
    return 1
  fi

  man="$state/releases/${current}.manifest"
  if [ ! -r "$man" ]; then
    _PROD_RELEASE_ERR="release manifest 가 없다: ${current}(${man}) — 반입 기록과 release 기록이 어긋났다"
    return 1
  fi
  if ! _prod_images_match "$man" "$current"; then
    _PROD_RELEASE_ERR="${_PROD_IMAGE_ERR} — 수집하지 않는다"
    return 1
  fi
  if ! _prod_git_sha_match "$man"; then
    _PROD_RELEASE_ERR="${_PROD_GIT_SHA_ERR} — 수집하지 않는다"
    return 1
  fi

  _PROD_RELEASE_COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$envf")
  [ -z "$project_override" ] || _PROD_RELEASE_COMPOSE+=(-p "$project_override")
  export BIDVECTOR_RELEASE_TAG="$current"

  # **해석된 compose 는 이 함수 안으로 들어오지 않는다**(수정 라운드 3 · Codex r2 high). 그 JSON 에는
  # 운영 env 파일이 준 값(DB 비밀값·운영자 자격)이 **치환된 채** 들어 있고, 변수 할당은 xtrace 아래에서
  # 그 값 전체를 추적에 찍는다. 아래 함수가 `local -`+`set +x` 로 그 구간만 가리고 **프로젝트 이름만**
  # 돌려준다(둘째 env 파일에 쓴 그 꼴 — 사본이 아니라 같은 수법이다).
  # `if ! cmd` 로 쓰지 않는다 — 그 안의 `$?` 는 **부정의 결과**(0)라 사유가 전부 기본 가지로 떨어진다
  # (이 라운드에 가드가 잡았다 — rc 는 3 인데 문면이 「해석하지 못했다」였다).
  _prod_resolved_project "${_PROD_RELEASE_COMPOSE[@]}" || {
    case "$?" in
      2) _PROD_RELEASE_ERR="${_PROD_SURFACE_ERR} — 수집하지 않는다" ;;
      3) _PROD_RELEASE_ERR="해석된 compose 프로젝트 이름을 읽지 못했다" ;;
      *) _PROD_RELEASE_ERR="운영 compose 를 해석하지 못했다" ;;
    esac
    return 1
  }
  proj="$_PROD_RESOLVED_PROJECT"
  if [ "$proj" != "$locked_project" ]; then
    _PROD_RELEASE_ERR="해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${proj} ≠ ${locked_project} — 잠금과 잔존·일회 컨테이너 이름이 다른 자리를 본다"
    return 1
  fi
  if ! _prod_oneoff_residue "$proj"; then
    _PROD_RELEASE_ERR="$_PROD_ONEOFF_ERR"
    return 1
  fi

  _PROD_RELEASE_REL="$current"
  _PROD_RELEASE_PROJECT="$proj"
  # 같은 해석에서 온 DB 식별자 셋 — 쓰는 자리는 요건 행 처분 하나다(빈 값 판정은 호출자가 한다).
  _PROD_RELEASE_PGUSER="$_PROD_RESOLVED_PGUSER"
  _PROD_RELEASE_PGDB="$_PROD_RESOLVED_PGDB"
  _PROD_RELEASE_APP_JDBC="$_PROD_RESOLVED_APP_JDBC"
  return 0
}

# ---------------------------------------------------------------------------
# M17/17E — **「app 이 붙는 DB == 내가 손댈 DB」 술어 한 자리**(code-review 17I R6-1).
#
# 17I 가 이 술어를 두 자리에 **사본**으로 두었다(반입 가드 · 요건 행 처분). 17E 의 탈퇴 파기가
# 셋째 사용처가 되므로 여기서 뽑는다 — 사본 셋은 한쪽만 고쳐지는 날이 오고, 그날 틀리는 쪽은
# **다른 DB 의 행을 지우는** 자리다.
#
# 술어는 URL 의 마지막 조각이 아니라 **URL 전체**다. DB 이름만 비교하면 두 축으로 열린다(17I 의
# v V4-3 실측): 호스트가 다른 서버여도 통과하고, `?currentSchema=shadow` 면 질의는 `public` 을
# 보는데 app 은 다른 스키마에 붙는다. 기대 형태는 운영자가 고를 수 있는 것이 아니다 — 질의가
# `docker exec` 로 **이 compose 의 postgres** 에 가므로, app 도 같은 서비스·같은 DB·매개변수 없이
# 붙어야 둘이 같은 자리를 본다.
#
# **끊는 자리는 호출자다**(이 파일의 관례) — 문면과 종료 코드가 래퍼마다 다르기 때문이다(반입은
# 「판정 불가」 2, 처분·파기는 「지우지 않았다」 3). 여기서는 판정과 **가린 표시값**만 낸다.
PROD_PG_SERVICE=postgres   # compose 서비스 이름 = 이 망 안에서의 호스트 이름
PROD_PG_PORT=5432          # 컨테이너 안 포트(운영 compose 는 publish 하지 않는다)

# <app 이 붙는 JDBC URL> <기대 DB 이름> → 0(같다) / 1(다르다)
#   다를 때만 `_PROD_APP_DB_SHOWN`(자격을 가린 표시값)을 채운다. `_PROD_APP_DB_WANT` 는 양쪽 다.
_prod_app_db_matches() {
  local app_jdbc="$1" db="$2" shown
  _PROD_APP_DB_SHOWN=""
  _PROD_APP_DB_WANT="jdbc:postgresql://${PROD_PG_SERVICE}:${PROD_PG_PORT}/${db}"
  [ "$app_jdbc" = "$_PROD_APP_DB_WANT" ] && return 0
  # 자격이 실릴 수 있는 **두 자리를 둘 다** 가린다 — 질의 매개변수와 authority(`//사용자:암호@호스트`).
  # 앞 판(17I 이전)은 `?` 뒤만 덮어서 `?` 없는 authority 꼴이 축어 그대로 stderr·journal 에 남았다.
  # 이 문면은 운영자가 티켓·채팅에 그대로 복붙하는 자리다.
  shown="${app_jdbc%%\?*}"
  [ "$shown" = "$app_jdbc" ] || shown="${shown}?<매개변수 생략>"
  case "$shown" in *@*) shown="jdbc:postgresql://<자격 생략>@${shown#*@}" ;; esac
  _PROD_APP_DB_SHOWN="$shown"
  return 1
}

# ---------------------------------------------------------------------------
# M16/16B — 래퍼 사이에 축어로 반복되던 블록 셋. #230 이 `_prod_release_context` 로 한 것과 **같은
# 이유·같은 꼴**이다(실패는 `_die` 가 아니라 `return 1` + 사유 변수 — 끊는 자리는 호출자다).
# 중복 래칫(`tools/duplication-ratchet.py` 의 셸 축)이 그 반복을 수로 센다.
#
# **호출부를 옮기는 것은 다른 변경이다.** 라이브러리로 뽑는 것은 여기서 하고, 다른 래퍼의 inline
# 블록을 이 함수로 바꾸는 것은 그 래퍼의 가드 단언을 다시 재는 slice 의 몫이다 — 지금 옮기면 이
# slice 가 남의 래퍼의 거동을 바꾼다.
# ---------------------------------------------------------------------------

# <인자…> → `--env-file`·`--state-dir`·`--project` **셋만** 받는 래퍼의 공통 파싱. 성공 시
# `_PROD_ARG_ENVF`·`_PROD_ARG_STATE`·`_PROD_ARG_PROJECT` 를 채운다. 실패는 1 과 `_PROD_ARG_ERR`.
#
# 두 사유를 **가른다**: 값 없는 플래그와 모르는 플래그다. 전자는 `shift 2` 가 `set -e` 아래에서
# 스크립트를 **아무 말 없이** 죽이는 자리였다(M15/15Q cr H-1) — 그 갈림이 이 함수의 요점이다.
_prod_common_args() {
  _PROD_ARG_ERR=""
  _PROD_ARG_ENVF=""
  _PROD_ARG_STATE=""
  _PROD_ARG_PROJECT=""
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --env-file | --state-dir | --project)
        if [ "$#" -lt 2 ]; then
          _PROD_ARG_ERR="$1 에 값이 없다 — 플래그 뒤에 값을 둔다"
          return 1
        fi
        case "$1" in
          --env-file) _PROD_ARG_ENVF="$2" ;;
          --state-dir) _PROD_ARG_STATE="$2" ;;
          --project) _PROD_ARG_PROJECT="$2" ;;
        esac
        shift 2
        ;;
      *)
        _PROD_ARG_ERR="알 수 없는 인자: $1"
        return 1
        ;;
    esac
  done
  return 0
}

# <인자…> → **수집 래퍼가 공유하는 플래그 다섯**을 집고, 그 밖의 인자는 `_PROD_ARG_REST` 에 **순서
# 그대로** 남긴다(호출자가 자기 플래그만 다시 돈다 — 두 돌기의 `case` 가 겹치지 않는다). 성공 시
# `_PROD_ARG_RUN_STATE_ROOT`·`_PROD_ARG_ENVF`·`_PROD_ARG_KONEPSENVF`·`_PROD_ARG_STATE`·
# `_PROD_ARG_PROJECT` 를 채운다. 실패는 1 과 `_PROD_ARG_ERR`.
#
# `_prod_common_args` 와 **다른 함수**인 이유: 저쪽은 플래그 셋만 받는 래퍼의 **전부**를 파싱하고
# (모르는 인자가 곧 오류다) 이쪽은 **일부**를 집는다. 둘을 하나로 묶으면 「모르는 인자」의 뜻이
# 호출자마다 갈린다.
#
# 값 없는 플래그와 모르는 플래그를 **가른다** — 전자는 `shift 2` 가 `set -e` 아래에서 스크립트를
# 아무 말 없이 죽이는 자리였다(M15/15Q cr H-1). 남긴 인자에서도 그 갈림은 호출자의 `_need` 가 든다.
_prod_collection_args() {
  _PROD_ARG_ERR=""
  _PROD_ARG_RUN_STATE_ROOT=""
  _PROD_ARG_ENVF=""
  _PROD_ARG_KONEPSENVF=""
  _PROD_ARG_STATE=""
  _PROD_ARG_PROJECT=""
  _PROD_ARG_REST=()
  while [ "$#" -gt 0 ]; do
    case "$1" in
      --run-state-root | --env-file | --koneps-env-file | --state-dir | --project)
        if [ "$#" -lt 2 ]; then
          _PROD_ARG_ERR="$1 에 값이 없다 — 플래그 뒤에 값을 둔다"
          return 1
        fi
        case "$1" in
          --run-state-root) _PROD_ARG_RUN_STATE_ROOT="$2" ;;
          --env-file) _PROD_ARG_ENVF="$2" ;;
          --koneps-env-file) _PROD_ARG_KONEPSENVF="$2" ;;
          --state-dir) _PROD_ARG_STATE="$2" ;;
          --project) _PROD_ARG_PROJECT="$2" ;;
        esac
        shift 2
        ;;
      *)
        _PROD_ARG_REST+=("$1")
        shift
        ;;
    esac
  done
  return 0
}

# <state 디렉터리> <프로젝트 덮어쓰기(없으면 빈 문자열)> → 프로젝트 잠금과 상태 디렉터리 잠금을
# **그 순서로** 잡는다. 성공 시 `_PROD_LOCK_PROJECT` 가 잠긴 이름이다. 실패는 1 과 `_PROD_LOCK_ERR` +
# **`_PROD_LOCK_EXIT`**(경합이면 4 · 그 밖은 3) — 그 갈림을 호출자마다 다시 적지 않는다.
_prod_stack_locks() {
  local state="$1" project_override="$2"
  _PROD_LOCK_PROJECT="${project_override:-$BIDVECTOR_PROD_PROJECT}"
  _PROD_LOCK_EXIT=3
  if ! _prod_project_lock "$_PROD_LOCK_PROJECT"; then
    [ -z "${_PROD_LOCK_BUSY:-}" ] || _PROD_LOCK_EXIT=4
    return 1
  fi
  if ! _prod_lock "$state/.lock" "이 상태 디렉터리"; then
    [ -z "${_PROD_LOCK_BUSY:-}" ] || _PROD_LOCK_EXIT=4
    return 1
  fi
  return 0
}

# <일회 컨테이너 이름> → 그 이름이 **전역에서** 비어 있는가. 실패는 1 과 `_PROD_ONEOFF_NAME_ERR`.
# 잔존 술어(`_prod_oneoff_residue`)와 다른 축이다 — 저쪽은 이 프로젝트의 남은 컨테이너를 세고 이쪽은
# **남의 프로젝트가 쓰는 같은 이름**을 본다(그 꼴이면 `run` 이 러너의 어느 코드도 아닌 값으로 죽는다).
_prod_oneoff_name_free() {
  local name="$1" clash
  _PROD_ONEOFF_NAME_ERR=""
  if ! clash="$(docker ps -aq --filter "name=^${name}$" 2>/dev/null)"; then
    _PROD_ONEOFF_NAME_ERR="일회 컨테이너 이름 충돌을 세지 못했다(docker ps 실패) — 판정 불가"
    return 1
  fi
  if [ -n "$clash" ]; then
    _PROD_ONEOFF_NAME_ERR="일회 컨테이너 이름 ${name} 를 이미 다른 컨테이너가 쓰고 있다 — 'docker ps -a --filter name=^${name}\$' 로 보고 치운 뒤 다시"
    return 1
  fi
  return 0
}

# <available 문턱MB> <swap 여유 문턱MB> → host 여력. 실패는 1 과 `_PROD_HEADROOM_ERR`.
#
# **읽는 자리가 인자가 아니라 환경이다**(`BIDVECTOR_MEMINFO`, 기본 `/proc/meminfo`) — 가드가 거절
# 갈래를 재려면 host 상태에 기대지 않아야 한다(M16/16A vr r1 F2 가 만든 규율). 이 host 는 earlyoom 이
# java 를 먼저 죽인 기록이 있고, 그래서 문턱이 상수가 아니라 **그 run 이 요구하는 한도의 함수**다.
_prod_host_headroom() {
  local floor_mb="$1" swapfree_min_mb="$2" meminfo avail swapfree
  _PROD_HEADROOM_ERR=""
  meminfo="${BIDVECTOR_MEMINFO:-/proc/meminfo}"
  if [ ! -r "$meminfo" ]; then
    _PROD_HEADROOM_ERR="메모리 정보를 읽지 못했다: ${meminfo} — host 여력을 판정할 수 없다"
    return 1
  fi
  avail="$(awk '/^MemAvailable:/ {print int($2/1024)}' "$meminfo")"
  swapfree="$(awk '/^SwapFree:/ {print int($2/1024)}' "$meminfo")"
  if [ "${avail:-0}" -lt "$floor_mb" ]; then
    _PROD_HEADROOM_ERR="available 메모리가 ${floor_mb}MB 미만이다(${avail}MB) — 이 host 는 earlyoom 이 java 를 먼저 죽인 기록이 있다. 기다린 뒤 다시"
    return 1
  fi
  if [ "${swapfree:-0}" -lt "$swapfree_min_mb" ]; then
    _PROD_HEADROOM_ERR="swap 여유가 ${swapfree_min_mb}MB 미만이다(${swapfree}MB) — 기다린 뒤 다시"
    return 1
  fi
  return 0
}

# ---------------------------------------------------------------------------
# M16/16F-2 — **메모리 짝과 ISO 주 유도**. 둘 다 일회 러너 래퍼들이 **축어로** 들고 있던 블록이고
# (셸 중복 래칫이 그 반복을 짝의 수로 센다 — 한도를 올리지 않는 길은 뽑는 것 하나다) 새 추출 래퍼가
# 셋째 사용처다. 옮기면서 거동은 바꾸지 않는다: 문면도 갈래도 호출자가 쓰던 그대로이고, 래퍼마다
# 갈리는 글자(한도 플래그 이름 · runbook 참조)만 **인자로** 받는다.
#
# 전제: 이 파일을 `source` 한 bash 셸이다(`[[ … =~ … ]]` 를 쓴다). 실패는 `_die` 가 아니라 `return 1`
# 과 사유 변수이고, 끊는 자리는 호출자다(이 파일의 관례).
# ---------------------------------------------------------------------------

# <없을 때의 쓰임> <깨졌을 때의 꼬리> → `jq` 가 **있고 도는가**. 실패는 1 과 `_PROD_JQ_ERR`.
#
# **도구가 깨진 것을 「그 파일이 깨졌다」로 읽으면 운영자가 엉뚱한 파일을 들여다본다** — cr R-1 이
# `_prod_second_env_ok` 에 세운 문턱이고, M16/16F-2 cr M-1 이 추출 래퍼에서 같은 부류를 다시 들었다
# (그쪽은 완결된 주의 표본 범위 기록을 `jq` 로 판정한다). 그래서 `jq` 로 **무엇을 판정하든** 그 판정
# **앞**에 이 두 줄이 선다. 갈리는 것은 문면 두 조각뿐이라 인자로 받는다 — 사본을 두면 한쪽만
# 고쳐지는 날이 온다.
_prod_jq_usable() {
  _PROD_JQ_ERR=""
  command -v jq >/dev/null 2>&1 || {
    _PROD_JQ_ERR="jq 가 필요하다 — $1"
    return 1
  }
  printf '{}' | jq -e . >/dev/null 2>&1 || {
    _PROD_JQ_ERR="jq 가 가장 단순한 JSON 도 읽지 못한다 — 도구가 깨졌다($2)"
    return 1
  }
  return 0
}

# <크기 표기> → MB 를 표준 출력으로. `<수>g`·`<수>m` 만 받는다(그 밖은 1). host 문턱을 상수로 두지
# 않기 위해서다(16A0 선례).
_prod_mem_mb() {
  local v="$1"
  case "$v" in
    *g | *G) [[ "${v%[gG]}" =~ ^[1-9][0-9]{0,3}$ ]] || return 1; echo $(( ${v%[gG]} * 1024 )) ;;
    *m | *M) [[ "${v%[mM]}" =~ ^[1-9][0-9]{0,6}$ ]] || return 1; echo "${v%[mM]}" ;;
    *) return 1 ;;
  esac
}

# <한도 플래그 이름> <한도 값> <힙 값> <runbook 참조> → `_PROD_MEM_LIMIT_MB`. 실패는 1 과 `_PROD_MEM_ERR`.
# 힙의 MB 는 **이 함수 안에서만** 쓴다(세 문면과 비교 하나) — 호출자 둘 다 읽지 않으므로 전역으로
# 내보내지 않는다(cr N-2: 아무도 읽지 않는 출력은 다음 사람에게 계약처럼 읽힌다).
#
# **두 값의 꼴을 같은 자리에서 묶는다**: 한쪽만 묶으면 다른 쪽의 오타가 JVM 의 불투명한 기동 실패가
# 된다. **한도는 힙보다 커야 한다**(16A0 실측): `-Xmx` 를 올려도 cgroup 이 그 한도에서 **커널 SIGKILL**
# 로 죽이며 그것은 Java `OutOfMemoryError` 가 아니라 137 이다. 값은 힙 + JVM 부대 비용(메타스페이스·
# 코드 캐시·GC·스택·네이티브 버퍼)이다.
_prod_mem_pair() {
  local flag="$1" limit="$2" heap="$3" runbook="$4" heap_mb
  _PROD_MEM_ERR=""
  if ! _PROD_MEM_LIMIT_MB="$(_prod_mem_mb "$limit")"; then
    _PROD_MEM_ERR="${flag} 의 꼴을 모른다(<수>g 또는 <수>m): ${limit}"
    return 1
  fi
  if ! heap_mb="$(_prod_mem_mb "$heap")"; then
    _PROD_MEM_ERR="--heap 의 꼴을 모른다(<수>g 또는 <수>m): ${heap}"
    return 1
  fi
  if [ "$_PROD_MEM_LIMIT_MB" -le "$heap_mb" ]; then
    _PROD_MEM_ERR="${flag}(${limit} = ${_PROD_MEM_LIMIT_MB}MB) 가 --heap(${heap} = ${heap_mb}MB) 보다 크지 않다 — cgroup 한도가 힙보다 작거나 같으면 JVM 이 OutOfMemoryError 가 아니라 커널 SIGKILL(137)로 죽고 그 종료는 러너의 어느 코드도 아니다(${runbook})"
    return 1
  fi
  return 0
}

# <주 표기> → ISO 주 표기의 **꼴**인가. 열거가 아니라 모양이고, 달력 왕복은 아래가 진다.
_prod_week_shape_ok() { [[ "$1" =~ ^[0-9]{4}-W(0[1-9]|[1-4][0-9]|5[0-3])$ ]]; }

# <주 표기> → 그 주의 월요일(`YYYY-MM-DD`). **그 해에 없는 주면 빈 출력**이다(호출자가 그 빈 값을
# 거절로 읽는다 — 꼴 정규식은 `2027-W53` 을 통과시키므로 달력을 읽는 자리는 이 왕복 하나다).
# 1월 4일이 언제나 ISO 1주라는 성질 + `%G-W%V` 왕복 검증.
_prod_week_monday() {
  local week="$1" year="${1%%-W*}" num="${1##*-W}" jan4 w1 mon
  jan4="$(TZ=Asia/Seoul date -d "${year}-01-04" +%F 2>/dev/null)" || return 0
  [ -n "$jan4" ] || return 0
  w1="$(TZ=Asia/Seoul date -d "${jan4} -$(( $(TZ=Asia/Seoul date -d "$jan4" +%u) - 1 )) days" +%F 2>/dev/null)" || return 0
  mon="$(TZ=Asia/Seoul date -d "${w1} +$(( (10#${num} - 1) * 7 )) days" +%F 2>/dev/null)" || return 0
  [ "$(TZ=Asia/Seoul date -d "$mon" '+%G-W%V' 2>/dev/null)" = "$week" ] || return 0
  printf '%s' "$mon"
}

# <주 표기> → 다음 주의 표기. 월요일을 구하지 못하면 1(호출자가 끊는다).
_prod_week_next() {
  local mon
  mon="$(_prod_week_monday "$1")"
  [ -n "$mon" ] || return 1
  TZ=Asia/Seoul date -d "${mon} +7 days" '+%G-W%V'
}

# **잠금의 자리는 환경에서 오지 않는다 — 고정 절대 경로다.** 앞 판은 `${TMPDIR:-/tmp}` 였고, `TMPDIR`
# 이 서로 다른 두 셸은 **다른 파일을 잠갔다** — 같은 프로젝트의 동시 반입이 환경 문자열 하나로 다시
# 열렸다(v V4-1). systemd unit 의 `PrivateTmp=yes` 도 같은 꼴이다. 그 설정이 가리는 것은 `/tmp` 와
# `/var/tmp` 뿐이라, FHS 의 잠금 자리는 unit 안팎이 **같은 파일**을 본다. tmpfs 라 재부팅에 지워지는
# 것도 맞다 — 잠금은 살아 있는 프로세스의 것이지 남겨 두는 기록이 아니다.
BIDVECTOR_PROD_LOCK_DIR=/run/lock/bidvector-v2

# <잠금 파일> <무엇> → `flock -n` 으로 잡는다(기다리지 않는다). 실패하면 1 과 `_PROD_LOCK_ERR` 를
# 남긴다 — 문면의 접두는 호출자마다 다르므로 끊는 것은 호출자가 한다.
#
# **경합과 전제 실패를 가른다**(M15/15M, cr H-1). 이 함수가 1 을 돌려주는 사유는 두 부류다: 자리·권한이
# 어긋난 **전제 실패**와, 남이 쥐고 있어 **이번만 못 잡은 경합**이다. 뒤엣것은 §9.1 이 「다음 주기로
# 미룬다」고 적는 **설계된 정상**이라 경보를 울리면 안 된다. 호출자가 그 둘을 **문면으로** 가르면
# 스타일 하나로 열리므로 여기서 `_PROD_LOCK_BUSY` 로 넘긴다(경합일 때만 `1`). 읽지 않는 호출자는
# 지금까지와 같다.
#
# **경합을 종료 코드로 못박는다**(v F1). `flock -n` 의 실패를 전부 경합으로 보면 **경합이 아닌 실패**
# (EBADF 65 · `flock` 부재 127 · 사용법 64)까지 busy 로 올라가고, 그러면 훑기가 `4` 로 끝나 운영의
# `SuccessExitStatus=4` 가 그것을 **영구히 삼킨다**(실측: `PATH=/nonexistent` 로 부르면 busy 가 섰다).
# `-E <코드>` 는 **경합일 때만** 그 코드를 돌려주므로(util-linux 2.39.3 실측: 경합 = 준 코드 · 획득 0 ·
# EBADF 65 · 부재 127 · 모르는 옵션 64) 갈림이 열거가 아니라 **구성**으로 닫힌다. `-E` 를 모르는
# util-linux 는 64 를 내므로 그 host 에서는 전부 전제 실패(`3`)다 — fail-closed 다.
#
# **코드는 sysexits(64~78) 밖에서 고른다**(v R2-3). util-linux 는 자기 오류에 그 범위를 쓰므로(실측
# 64·65), 범위 안의 값을 쓰면 「경합」과 「도구 오류」가 언젠가 같은 수로 만날 수 있다. 200 은 그
# 범위 밖이고 셸이 특별히 보는 자리(126·127·128+n)도 아니다 — `( exit 200 )` 이 200 으로 돌아옴을 쟀다.
_PROD_LOCK_BUSY_CODE=200
_prod_lock() {
  local f="$1" what="$2" fd rc=0
  _PROD_LOCK_ERR=""
  _PROD_LOCK_BUSY=""
  exec {fd}>>"$f" || { _PROD_LOCK_ERR="${what} 잠금 파일을 열지 못했다: $f"; return 1; }
  flock -n -E "$_PROD_LOCK_BUSY_CODE" "$fd" || rc=$?
  if [ "$rc" -ne 0 ]; then
    if [ "$rc" -eq "$_PROD_LOCK_BUSY_CODE" ]; then
      _PROD_LOCK_ERR="다른 반입·되돌림·훑기가 ${what}에서 돌고 있다($f) — 끝난 뒤 다시"
      _PROD_LOCK_BUSY=1
    else
      _PROD_LOCK_ERR="${what} 잠금을 시험하지 못했다 — flock 종료 ${rc}(경합이 아니다): $f"
    fi
    eval "exec ${fd}>&-" 2>/dev/null || true
    return 1
  fi
  BIDVECTOR_LOCK_FDS="${BIDVECTOR_LOCK_FDS:-} $fd"
}

# <프로젝트 이름> → 그 프로젝트의 잠금. **잠금 둘의 순서는 프로젝트 먼저, 그 다음 상태 디렉터리**이고
# 셋 스크립트가 같은 순서를 쓴다(교착이 생길 수 없다 — 셋 다 기다리지 않는다).
_prod_project_lock() {
  local proj="$1" owner mode
  _PROD_LOCK_ERR=""
  _PROD_LOCK_BUSY=""
  mkdir -p "$BIDVECTOR_PROD_LOCK_DIR" 2>/dev/null \
    || { _PROD_LOCK_ERR="잠금 디렉터리를 만들지 못했다: ${BIDVECTOR_PROD_LOCK_DIR}"; return 1; }
  # **자리의 소유자와 권한을 본다.** `/run/lock` 은 sticky·world-writable(1777)이고 tmpfs 라 재부팅마다
  # 비므로, 그 사이 다른 계정이 이 이름을 선점할 수 있다. 남이 소유한 자리는 잠금이 서로 안 보이게
  # 만들고, group/other 쓰기가 열린 자리는 **잠금 파일을 지워 inode 를 가르는** 우회를 누구에게나
  # 연다(v V5-2 실측: 쥐어진 잠금의 파일을 지우면 다음 반입이 새 inode 를 잠그고 지나간다).
  # 부팅 때 자리를 미리 만드는 법은 runbook §1.4 의 tmpfiles.d 한 줄.
  owner="$(stat -c '%u' "$BIDVECTOR_PROD_LOCK_DIR" 2>/dev/null || true)"
  mode="$(stat -c '%a' "$BIDVECTOR_PROD_LOCK_DIR" 2>/dev/null || true)"
  if [ "$owner" != "$(id -u)" ]; then
    _PROD_LOCK_ERR="잠금 디렉터리의 소유자가 내가 아니다(${BIDVECTOR_PROD_LOCK_DIR} uid=${owner:-?} ≠ $(id -u)) — 남이 선점한 자리에서는 잠금이 서로 보이지 않는다. runbook §1.4"
    return 1
  fi
  # 마지막 세 자리가 ugo 다(앞의 setuid·setgid·sticky 자리는 쓰기 권한과 무관하다). `022` = g+o 쓰기.
  if [ -z "$mode" ] || [ "$(( 8#${mode: -3} & 8#022 ))" -ne 0 ]; then
    _PROD_LOCK_ERR="잠금 디렉터리의 권한을 읽지 못했거나 group/other 쓰기가 열려 있다(${BIDVECTOR_PROD_LOCK_DIR} mode=${mode:-?}) — 잠금 파일을 지워 우회할 수 있다. runbook §1.4"
    return 1
  fi
  _prod_lock "${BIDVECTOR_PROD_LOCK_DIR}/prod.${proj}.lock" "프로젝트 ${proj}"
}

_prod_unlock_all() {
  local fd
  for fd in ${BIDVECTOR_LOCK_FDS:-}; do
    flock -u "$fd" 2>/dev/null || true
    eval "exec ${fd}>&-" 2>/dev/null || true
  done
  BIDVECTOR_LOCK_FDS=""
}

# <상태 디렉터리> <release> → 그 release 의 마이그레이션 목록(정렬). manifest 가 없으면 1 을 돌려준다.
_prod_migrations() {
  local man="$1/releases/$2.manifest"
  [ -r "$man" ] || return 1
  grep -E '^migration=' "$man" | cut -d= -f2- | sort
}

# <상태 디렉터리> <from release> <to release> → from 에만 있는 마이그레이션(= 되돌리면 넘어야 하는 것).
# 둘 중 하나라도 manifest 를 못 읽으면 1 을 돌려준다(판정 불가 — 호출자가 끊는다).
_prod_migrations_lost() {
  local state="$1" from="$2" to="$3"
  _prod_migrations "$state" "$from" >/dev/null || return 1
  _prod_migrations "$state" "$to"   >/dev/null || return 1
  comm -23 <(_prod_migrations "$state" "$from") <(_prod_migrations "$state" "$to")
}

# ── 둘째 env 파일 — compose 템플릿 **밖**의 설정을 일회 컨테이너까지 넘기는 통로 ──────────────
# M15/15Q 가 relay 래퍼에 세우고 **M15/15U 가 수집 래퍼와 공유하게 뽑았다.** 사본 둘을 두면 한쪽만
# 고쳐지는 날이 온다(v2-지침서 §5 중복 금지) — 이 통로의 술어는 여기 하나다.
#
# 이 통로가 왜 좁혀야 하는가: compose 의 최상위 `--env-file` 은 **보간에만** 쓰여 컨테이너에 닿지
# 않으므로(실측) 둘째 파일이 컨테이너까지 가는 길은 `run --env-from-file` 하나다. 그리고 그 값은 서비스가
# 선언한 env 에 **더하고, 같은 이름이면 이긴다**(실측). 그래서 이 파일에 들어온 `JAVA_TOOL_OPTIONS` 나
# `BIDVECTOR_PERSISTENCE_JDBCURL` 한 줄이 **반입 가드를 거치지 않은 채** compose 가 준 값을 덮는다
# (`_prod_config_surface_ok` 는 해석된 compose 만 본다 — 이 파일은 그 밖이다). 통로 이름을 열거해
# 거부하면 새 이름 하나로 다시 열리므로 **표면 자체를 등식으로** 닫는다.
#
# 허용 이름은 손으로 열거하지 않고 **속성 이름에서 만든다** — Spring 의 `SystemEnvironmentPropertyMapper`
# 가 환경 변수 후보를 **둘** 만든다(dash 제거 · dash→`_`). 두 사상을 여기서 같은 규칙으로 되풀이하면
# 「문서에 적힌 철자」와 「바인딩되는 철자」가 갈리지 않는다.
#
# 호출자가 쓰는 자리:
#   BIDVECTOR_SECOND_ENV_REQUIRED_PROPS=( <속성 이름…> )   # 없으면 거절
#   BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS=( <속성 이름…> )   # 있어도 되고 없어도 된다
#   _prod_stub_trap_install                                  # 해석 **앞**에 신호 trap 을 건다
#   _prod_second_env_ok <경로> <라벨> <자리 참조> || _die "$_PROD_SECOND_ENV_ERR" 3
#   <그 뒤> "$_PROD_SECOND_ENV_ABS"                          # 재는 것과 넘기는 것이 **같은 경로**다
BIDVECTOR_SECOND_ENV_REQUIRED_PROPS=()
BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS=()

# <속성 이름> → 그 속성이 받는 환경 변수 이름 둘
_prod_spring_env_names() {
  local p="$1" dots
  dots="$(printf '%s' "$p" | tr '.' '_' | tr '[:lower:]' '[:upper:]')"
  printf '%s\n' "${dots//-/}"   # dash 제거   — bidvector.…bot-credential → …BOTCREDENTIAL
  printf '%s\n' "${dots//-/_}"  # dash → `_`  — bidvector.…bot-credential → …BOT_CREDENTIAL
}
_prod_second_env_allowed_names() {
  local p
  # 빈 배열에서도 `set -u` 아래 안전한 꼴로 펼친다(선택 속성이 없는 호출자가 있다).
  for p in ${BIDVECTOR_SECOND_ENV_REQUIRED_PROPS[@]+"${BIDVECTOR_SECOND_ENV_REQUIRED_PROPS[@]}"} \
           ${BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS[@]+"${BIDVECTOR_SECOND_ENV_OPTIONAL_PROPS[@]}"}; do
    _prod_spring_env_names "$p"
  done
}

# **임시 자리는 부모가 만들고 부모가 치운다**(cr R-7 · N-2). 해석 함수는 명령 치환 `$( )` 안에서 돌므로
# **서브셸**이고, 거기서 전역에 적은 자리는 부모에게 건너오지 않는다(첫 판이 그래서 신호 뒤에 자리를
# 남겼다 — 실측). `RETURN` trap 도 서브셸 안에서만 도므로 신호 갈래를 덮지 못한다.
_PROD_STUB_DIR=""
# `|| true` — 지우지 못한 것이 이 자리의 반환값을 바꾸지 않는다(cr N-4).
_prod_stub_cleanup() {
  [ -z "$_PROD_STUB_DIR" ] || rm -rf "$_PROD_STUB_DIR" || true
  _PROD_STUB_DIR=""
}
_prod_stub_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  _prod_stub_cleanup
  kill -s "$sig" $$
}
# `$$` 는 이 함수가 서브셸이 아니므로 **부르는 스크립트의 PID** 다(trap 이 그것을 자살시킨다).
_prod_stub_trap_install() {
  trap '_prod_stub_on_signal TERM' TERM
  trap '_prod_stub_on_signal INT' INT
  trap '_prod_stub_on_signal HUP' HUP
}

# **키 집합은 소비자와 같은 해석기로 뽑는다**(v H-1). 앞 판은 줄마다 **첫 `KEY=` 를 sed 로** 뽑았고,
# compose 의 dotenv 해석기는 **따옴표로 닫힌 값 뒤의 둘째 대입을 새 변수로** 읽는다 — 그래서
# `…ROUTEKEY="rk" BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:evil` 한 줄이 래퍼의 모든 검사를 통과하고
# 컨테이너에는 그 DB 자격 통로가 들어갔다(verifier 실측). 술어가 **소비자와 다른 문법**에 걸려 있으면
# 꼴을 하나씩 막는 처방은 다음 꼴에서 다시 열린다. 그래서 문법을 늘리지 않고 **해석기를 바꾼다**:
# `env_file:` 로 이 파일을 받는 stub 서비스에 `docker compose config` 를 돌려 그 서비스의 environment
# 키 집합을 읽는다.
#
# **두 해석기가 같다는 것은 실측이다**(M15/15Q evidence commands — 정상 · 우회 넷 · 버려짐 셋 · 빈 파일,
# 아홉 입력 전부에서 `config`+`env_file:` 의 키 집합 == `run --env-from-file` 이 컨테이너에 넣는 키 집합).
#
# **값은 어디로도 나가지 않는다** — `config` 출력은 변수로 받아 `jq` 가 **키만** 낸다(argv·화면·로그
# 어디에도 값이 없다). stderr 는 버린다.
# 돌려주는 코드: 0 해석함 · 1 **compose 가 거절했다**(그 파일의 일) · 2 그 밖의 도구가 어긋났다
# (`mktemp`·`jq` — 그 파일의 일이 **아니다**, cr R-1). 호출자가 둘을 다른 문면으로 낸다.
_prod_second_env_parsed_keys() { # <파일 절대 경로> <stub 디렉터리 — 부모가 만들어 준다>
  # **추적을 이 함수 안에서만 끈다**(Codex r1 high). `out="$(docker compose … config --format json)"`
  # 의 할당은 xtrace 아래에서 **치환된 값 전체**를 찍는다 — 그 JSON 에 둘째 env 파일의 값(서비스
  # 키)이 들어 있다. `local -` 가 옵션을 함수 지역으로 만들어 반환 시 원래대로 돌아가므로, 호출자가
  # `bash -x` 로 띄운 추적은 **이 구간만** 비고 나머지는 그대로 보인다. 래퍼마다 맨 위에서 `set +x`
  # 를 하는 꼴(경보 스크립트)은 추적 전체를 지워 운영자의 진단도 함께 지우고, **값을 만지는 자리가
  # 여기 하나**라 그 넓은 보호가 막는 것이 더 없다 — 대신 이 한 자리가 **네 수집 래퍼 전부**를 덮는다.
  local - f="$1" stub="$2" out keys rc=0
  set +x
  # **경로를 JSON 문자열로 넣는다**(v L-2). 따옴표 없이 넣으면 경로의 ` #' 이 YAML 주석이 되어
  # `config` 가 **다른 파일**을 읽는다 — 그러면 검사한 파일과 컨테이너가 받는 파일이 갈린다(실측).
  {
    printf 'name: bidvector-second-env-check\n'
    printf 'services:\n'
    printf '  probe:\n'
    printf '    image: bidvector-second-env-check:none\n'
    printf '    env_file:\n'
    printf '      - %s\n' "$(jq -Rn --arg p "$f" '$p')"
  } > "$stub/compose.yaml" || return 2
  # **평소 환경으로 부른다 — 문턱 둘과 같은 env 다.** 한때 이 호출만 `env -i "PATH=$PATH"` 로
  # 좁혔는데(v L-3 처방의 절반), 그것이 `HOME`·`DOCKER_CONFIG` 까지 떨어뜨려 **compose 가 사용자
  # 플러그인으로 깔린 host 에서 매 run 이 「통째로 버렸다」로 끝나게** 했다(cr N-1 실측 — docker 는
  # `HOME` 이 없으면 `/etc/passwd` 로 되돌아가지 않는다). 그 좁힘은 지금 아무것도 막지 않는다 —
  # 아래 「값에 `$` 를 쓰지 않는다」 전제가 **해석보다 먼저** 파일 전수를 보므로 여기 닿는 파일에는
  # `$` 가 한 글자도 없고, 두 해석기 어느 쪽에서도 보간이 **일어날 수 없다**(cr N-1 처방 ⓐ).
  out="$(docker compose -f "$stub/compose.yaml" config --format json 2>/dev/null)" || rc=$?
  [ "$rc" -eq 0 ] || return 1
  keys="$(printf '%s' "$out" | jq -r '.services.probe.environment // {} | keys[]' 2>/dev/null)" || return 2
  printf '%s' "$keys" | sort -u
}

# 주석·빈 줄이 아닌 줄의 수 — **해석기가 파일을 통째로 버렸는가**를 가르는 데만 쓴다(v L-1). 닫히지
# 않은 따옴표·`"v" !!x`·`${X:?m}` 같은 줄이 있으면 compose 는 rc 0 으로 **파일 전체를 무시한다** —
# 그대로 두면 러너가 「설정이 비었다」로 끝나 진단이 엉뚱한 곳을 가리킨다.
_prod_second_env_content_lines() { sed -n '/^[[:space:]]*$/d; /^[[:space:]]*#/d; p' "$1" | grep -c '' || true; }

# <경로> <라벨> <자리 참조> → 0 이면 `_PROD_SECOND_ENV_ABS` 에 **해석된 절대 경로**가 있다.
# 어긋나면 1 과 `_PROD_SECOND_ENV_ERR`(종료 코드는 호출자가 정한다 — 세 래퍼 모두 전제 실패 `3` 이다).
_prod_second_env_ok() {
  local f="$1" label="$2" where="$3" abs mode keys content_n parse_rc=0 stray_raw stray_named stray_odd p
  _PROD_SECOND_ENV_ERR=""
  _PROD_SECOND_ENV_ABS=""
  # **이 파일은 부르는 사용자가 직접 읽어야 한다**(cr H-2). 앞 판의 `EnvironmentFile=` 은 systemd
  # manager(root)가 읽어 환경으로 넘겼지만, 이제는 래퍼와 docker CLI 가 `User=` 로 읽는다.
  if [ ! -r "$f" ]; then
    _PROD_SECOND_ENV_ERR="${label} 파일을 읽지 못했다: ${f} — 이 파일은 **이 스크립트를 돌리는 사용자**($(id -un))가 직접 읽는다(${where} 의 'install -m 600 -o \$USER'). root 전용으로 조이면 매 run 이 여기서 멈춘다"
    return 1
  fi
  # **경로를 한 번만 풀고 그 뒤로는 그것만 쓴다**(cr R-2). 해석·권한·금지 속성 스캔·컨테이너 전달이
  # **같은 것을 보아야** 「술어와 소비자가 같은 것을 본다」가 경로 축에서도 참이 된다.
  abs="$(readlink -f "$f" 2>/dev/null || true)"
  if [ -z "$abs" ]; then
    _PROD_SECOND_ENV_ERR="${label} 의 절대 경로를 구하지 못했다: ${f}"
    return 1
  fi
  # **other 에 한 비트라도 열려 있으면 거절한다.** 이 파일은 자격을 담는다 — 잠금 자리의 권한을 보는
  # `_prod_project_lock` 과 같은 축이다. 소유자 **등식**은 걸지 않는다: `root:<내 group> 0640` 처럼
  # 읽을 수 있고 좁은 배치가 있고, 그것까지 거절하면 도는 host 를 멈춘다. group 은 잠금 자리 술어
  # (`& 022`)보다 느슨하다 — 그 틈은 설치 절차의 「그 사용자의 전용 group」이 닫는다.
  mode="$(stat -c '%a' "$abs" 2>/dev/null || true)"
  if [ -z "$mode" ] || [ "$(( 8#${mode: -3} & 8#007 ))" -ne 0 ]; then
    _PROD_SECOND_ENV_ERR="${label} 의 권한을 읽지 못했거나 other 에 열려 있다(${f} mode=${mode:-?}) — 이 파일은 자격을 담는다(${where}). 'chmod 600' 뒤에 다시"
    return 1
  fi
  # ── compose 문턱 둘 — 이 파일을 그 해석기로 읽기 **전에** 선다 ─────────────────
  # 아래 `run --pull never` 가 compose 판에 기댄다 — 문턱이 반입에만 있으면 내려앉은 host 에서 「알 수
  # 없는 플래그」의 종료 코드가 러너 자신의 「1 예외」와 섞인다. 이 둘이 **먼저** 서야 아래 해석의
  # 실패가 「판이 낡았다」와 섞이지 않는다.
  _prod_compose_version_ok || { _PROD_SECOND_ENV_ERR="$_PROD_COMPOSE_VER_ERR"; return 1; }
  # **`run --env-from-file` 을 아는 판인가** — 같은 축의 둘째 문턱이다. 판 번호로 묻지 않고 **그 도구에게
  # 직접** 묻는다(이 플래그가 들어온 판 번호를 지어내면 그 수가 곧 거짓이 되는 자리다). 모르면 둘째 env
  # 파일이 컨테이너에 닿지 않고, 그 run 은 설정을 채웠는데도 기동 실패로 끝난다.
  # 여기서는 **파이프를 물리지 않는다**: `docker … | grep -q` 는 플래그 줄이 앞쪽에 있어 docker 를
  # SIGPIPE 로 죽일 수 있고, `pipefail` 아래에서 그 141 이 「모르는 판」으로 읽힌다. 값으로 받아 맞춘다.
  # **빈 출력은 따로 말한다**(cr L-6) — 「플래그가 없다」와 「도움말을 받지 못했다」는 고칠 자리가 다르다.
  local run_help
  run_help="$(docker compose run --help 2>/dev/null || true)"
  if [ -z "$run_help" ]; then
    _PROD_SECOND_ENV_ERR="'docker compose run --help' 이 아무것도 내지 않았다 — 플래그 지원을 판정할 수 없다(docker 가 깨졌거나 권한이 없다). 'docker compose version' 을 먼저 본다"
    return 1
  fi
  case "$run_help" in
    *--env-from-file*) ;;
    *)
      _PROD_SECOND_ENV_ERR="이 docker compose 는 'run --env-from-file' 을 모른다 — ${label} 가 일회 컨테이너에 닿지 않는다(${where}). compose 를 올린다"
      return 1 ;;
  esac
  # **`jq` 도 같은 문턱을 받는다**(cr R-1). 아래 키 집합 조회는 compose 와 `jq` 두 도구를 지나는데,
  # `jq` 가 깨진 것을 「그 파일이 깨졌다」로 읽으면 운영자가 엉뚱한 파일을 들여다본다.
  _prod_jq_usable "${label} 의 키 집합을 compose 출력에서 뽑는 데 쓴다" "${label} 의 일이 아니다" || {
    _PROD_SECOND_ENV_ERR="$_PROD_JQ_ERR"
    return 1
  }
  # **경로에도 `$` 를 쓰지 않는다**(v M-1). 경로는 stub YAML 의 **값**으로 들어가고 compose 는 그 값을
  # 보간한다 — JSON 인용은 YAML 파싱만 닫고 보간은 닫지 않는다. 그래서 `…/${NOPE:-relay.env}` 는
  # `config` 가 이웃을, `run --env-from-file` 이 그 파일을 읽게 만든다(실측).
  case "$abs" in
    *'$'*)
      _PROD_SECOND_ENV_ERR="${label} 의 경로에 '\$' 가 있다 — 그 글자는 compose 가 stub 의 값으로 보간해서, 검사한 파일과 컨테이너가 받는 파일이 갈린다. '\$' 없는 경로에 두고 다시(${where} 의 자리가 그 꼴이다)"
      return 1 ;;
  esac
  # **값에도 `$` 를 쓰지 않는다**(v L-3). `config` 와 `run --env-from-file` 은 `${VAR}` 를 **서로 다른
  # env** 로 푼다 — `$` 가 한 글자도 없으면 조회가 일어날 수 없어 둘이 같은 파일을 같게 읽는다. 이것은
  # 키 집합을 뽑는 문법이 아니라 **좁히는 전제**다(거절만 더할 수 있고 통과를 만들 수 없다).
  #
  # **값 자리만 본다**(cr N-3) — 주석·빈 줄은 건너뛰고 첫 `=` **뒤**를 본다. 주석에 쓴 `$` 까지 거절하면
  # 운영자가 고칠 수 없는 자리를 가리키게 된다(`=` 가 없는 줄은 해석기가 따로 끊는다).
  if sed -n '/^[[:space:]]*#/d; s/^[^=]*=//p' "$abs" | grep -q '\$'; then
    _PROD_SECOND_ENV_ERR="${label} 의 **값**에 '\$' 가 있다(${f}) — 값의 \${VAR} 는 compose 의 두 통로가 **서로 다른 env** 로 풀어 같은 파일이 다르게 읽힌다(${where} 의 값에는 '\$' 가 필요 없다). 그 글자를 지운다(문면은 줄 내용을 옮기지 않는다)"
    return 1
  fi
  _PROD_STUB_DIR="$(mktemp -d)" || {
    _PROD_SECOND_ENV_ERR="${label} 의 키 집합을 뽑는 **도구**가 어긋났다(임시 자리를 만들지 못했다) — ${label} 의 일이 아니다. TMPDIR 를 본다"
    return 1
  }
  keys="$(_prod_second_env_parsed_keys "$abs" "$_PROD_STUB_DIR")" || parse_rc=$?
  _prod_stub_cleanup
  if [ "$parse_rc" -eq 2 ]; then
    _PROD_SECOND_ENV_ERR="${label} 의 키 집합을 뽑는 **도구**가 어긋났다(stub 쓰기·jq) — ${label} 의 일이 **아니다**. 임시 자리와 jq 를 본다"
    return 1
  fi
  content_n="$(_prod_second_env_content_lines "$abs")"
  # **읽지 못했거나 키가 0 인데 내용 줄이 있다 = 해석기가 이 파일을 통째로 버렸다.**
  # 두 갈래를 한 문면으로 모으는 이유: `config` 는 그런 입력에 **rc 1 로 말하지만**(실측)
  # `run --env-from-file` 은 **rc 0 으로 조용히 버린다**(verifier 실측). 소비자 쪽이 조용하므로 여기서
  # 크게 말하는 것이 이 검사의 값이다.
  if [ "$parse_rc" -ne 0 ] || { [ -z "$keys" ] && [ "$content_n" != 0 ]; }; then
    if [ "$content_n" = 0 ]; then
      _PROD_SECOND_ENV_ERR="${label} 를 compose 해석기로 읽지 못했다(${f} — 내용 줄이 0 이다) — 판정 불가. 'docker compose version' 과 그 파일의 권한을 본다"
      return 1
    fi
    _PROD_SECOND_ENV_ERR="compose 해석기가 ${label} 를 **통째로 버렸다**(${f} — 내용 줄 ${content_n} 인데 키가 0 이다). 닫히지 않은 따옴표 · 값 뒤의 '!!' · '\${VAR:?…}' · 'KEY=' 모양이 아닌 줄이 그렇게 만든다. **일회 컨테이너 쪽은 이것을 조용히 버린다** — 그대로 두면 러너가 '설정이 비었다'로 끝나 엉뚱한 곳을 가리킨다(문면은 줄 내용을 옮기지 않는다 — 이 파일은 자격을 담는다)"
    return 1
  fi
  # **거절 문면은 이름을 전수로 찍지 않는다**(M15/15R, S-7). 여기 보이는 키는 compose 의 dotenv 해석기가
  # **이 파일의 바이트에서** 만들어 낸 이름이고(따옴표 뒤의 둘째 대입을 새 변수로 읽는다 — v H-1), 그래서
  # 편집 사고가 자격 조각을 키 **이름**으로 만들 수 있다. journal 은 지우기 어려우므로 **환경 변수 이름
  # 꼴만** 찍고 나머지는 개수로만 말한다. 거절 자체는 꼴과 무관하게 그대로다.
  # 남는 자리: 이름 꼴인 조각(`LEAKED_123456` 따위)은 여전히 찍힌다 — 이름을 전부 가리면 운영자가 무엇을
  # 지워야 하는지 모른다(등재된 제한).
  stray_raw="$(comm -23 <(printf '%s\n' "$keys" | grep -v '^$' | sort -u) <(_prod_second_env_allowed_names | sort -u))"
  if [ -n "${stray_raw//[[:space:]]/}" ]; then
    # **글자 범위를 로캘에서 떼어 놓는다**(cr L-6) — `[A-Z]` 는 로캘의 조합 순서에 따라 뜻이 달라질 수
    # 있고, 이것은 **무엇을 journal 에 찍을지 고르는 보안 술어**다. 이 두 줄에만 건다.
    stray_named="$(printf '%s\n' "$stray_raw" | LC_ALL=C grep -E '^[A-Z][A-Z0-9_]*$' | tr '\n' ' ' || true)"
    stray_odd="$(printf '%s\n' "$stray_raw" | grep -v '^$' | LC_ALL=C grep -cvE '^[A-Z][A-Z0-9_]*$' || true)"
    _PROD_SECOND_ENV_ERR="${label} 에 ${where} 밖의 키가 있다: 이름 꼴 ${stray_named:-(없음) }· 이름 꼴이 아닌 키 ${stray_odd} 개(이름을 찍지 않는다 — 그 이름은 이 파일의 바이트에서 만들어진 것이라 자격 조각일 수 있다) — 이 파일은 일회 컨테이너의 env 를 **덮으므로**, 여기 들어온 이름 하나가 반입 가드를 거치지 않고 compose 가 준 값을 이긴다. ${where} 의 키만 둔다(키는 compose 자신의 해석기가 뽑은 것이다 — 한 줄에 대입이 둘이면 둘 다 보인다)"
    return 1
  fi
  for p in ${BIDVECTOR_SECOND_ENV_REQUIRED_PROPS[@]+"${BIDVECTOR_SECOND_ENV_REQUIRED_PROPS[@]}"}; do
    local n found=""
    while IFS= read -r n; do
      [ -n "$n" ] || continue
      case $'\n'"${keys}"$'\n' in *$'\n'"$n"$'\n'*) found=1 ;; esac
    done < <(_prod_spring_env_names "$p")
    if [ -z "$found" ]; then
      _PROD_SECOND_ENV_ERR="${label} 에 필수 키가 없다(${p} — $(_prod_spring_env_names "$p" | tr '\n' ' ')) — ${where} 를 채우거나 그 파일을 가리키는 인자를 본다. **값이 비었는지는 여기서 보지 않는다**(그 갈래는 러너가 기동 거부로 말한다)"
      return 1
    fi
  done
  _PROD_SECOND_ENV_ABS="$abs"
  return 0
}

# ── 실행 상태 자리 — 두 수집 갈래가 함께 쓰는 술어 ─────────────────────────────
# M15/15U·15V 가 `tools/prod-collection.sh` 안에 세운 것을 M16/16A 가 여기로 뽑았다. 사유는 이 파일의
# 머리말 그대로다 — **사본 둘은 한쪽만 고쳐지는 날이 온다**(`_prod_second_env_ok` 를 relay 와 공유한
# 그 사유). 개찰 갈래가 글자 그대로 같은 것을 요구하므로, 뽑지 않으면 사본이 셋이 된다.
#
# **갈래마다 다른 것은 이름과 runbook 자리뿐이다.** 모양(두 층 · 모드 · setgid · gid 등식 · 심링크 ·
# 저장소 밖 · `:` 금지)은 같다. 그 둘을 전역으로 받는 이유는 이 파일의 기존 관례와 같다
# (`BIDVECTOR_SECOND_ENV_REQUIRED_PROPS` — 호출자가 자기 축을 선언하고 술어는 그것을 읽는다).
#
# 거절은 **`return 1` + `_PROD_RUN_STATE_ERR`** 다(이 파일의 다른 술어와 같은 꼴). 종료 코드를 정하는
# 것은 호출자다 — 래퍼마다 전제 실패의 수가 자기 표에서 온다.
_PROD_RUN_STATE_BRANCH_LABEL="실행 상태 갈래 디렉터리"
_PROD_RUN_STATE_LEAF_LABEL="잎 디렉터리"
# **root 의 이름과 그 인자의 플래그도 호출자가 고친다**(M16/16F-2). 추출 래퍼는 같은 모양의 뿌리를
# **둘** 쓴다(실행 상태 · 출력) — 술어를 사본으로 두지 않고 뿌리만 바꿔 두 번 부르므로, 거절 문면이
# 어느 뿌리의 것인지 이 둘이 말한다. 기본값은 옮기기 전의 축어 그대로다(형제 래퍼의 거동 0).
_PROD_RUN_STATE_ROOT_LABEL="실행 상태 root"
_PROD_RUN_STATE_ROOT_FLAG="--run-state-root"
# 처방 문면이 가리키는 runbook 자리 — 선행 단계(소유·권한을 세우는 한 번)와 인자 축이 다른 절이다.
_PROD_RUN_STATE_RUNBOOK_SETUP="runbook §14.1"
_PROD_RUN_STATE_RUNBOOK_ARG="runbook §14 ①"
_PROD_RUN_STATE_ERR=""
_PROD_RUN_STATE_ABS=""
_PROD_RUN_STATE_GID=""
_PROD_RUN_STATE_DIR=""

# **저장소 포함 판정은 실경로 대 실경로다**(M15/15U r1 — cr medium · vr M1). `BIDVECTOR_PROD_REPO_ROOT`
# 는 `pwd` 가 심링크를 유지하는 **논리** 경로이고 비교 대상은 `readlink -f` 로 **해석된** 경로다. 둘을
# 그대로 맞대면 심링크된 저장소 경로로 래퍼를 부르는 배치에서 저장소 **안**을 가리키는 자리가 통과한다
# (실측: 논리 비교 MISSED · 실경로 비교 CAUGHT). runbook 은 `WorkingDirectory=<저장소>` 가 심링크인
# 배치를 배제하지 않는다. 그래서 **비교만** 양쪽에 건다 — 어느 쪽에 걸려도 거절이다(겹 둘).
_PROD_REPO_ROOT_REAL="$(readlink -f "$BIDVECTOR_PROD_REPO_ROOT" 2>/dev/null || printf '%s' "$BIDVECTOR_PROD_REPO_ROOT")"

# <실경로> <무엇> <원문 경로> → 저장소 안이면 거절. 실험 입력은 커밋되지 않는다.
# 러너도 같은 판단을 하지만(`requireOutsideRepository`) **이 배치에서는 아무것도 보지 못한다**(vr L5):
# 컨테이너가 받는 경로는 고정이고 그 안에 저장소 표식이 없으므로, host 쪽 실경로가 저장소 안이어도
# 러너 쪽 가드는 통과한다. **그래서 이 래퍼가 유일한 겹이다.**
_prod_run_state_outside_repository() {
  local abs="$1" what="$2" raw="$3" root
  for root in "$BIDVECTOR_PROD_REPO_ROOT" "$_PROD_REPO_ROOT_REAL"; do
    case "$abs/" in
      "$root"/*)
        _PROD_RUN_STATE_ERR="${what} 가 저장소 안이다(${raw} → ${abs}) — 실험 입력은 커밋되지 않는다. 저장소 밖의 자리를 준다(${_PROD_RUN_STATE_RUNBOOK_ARG})"
        return 1 ;;
    esac
  done
  return 0
}

# <경로> <무엇> → 그 자리가 심링크면 거절.
# **두 층 가운데 어느 것도 심링크여서는 안 된다**(M15/15U r1 — vr M1 의 배치가 바로 그 꼴이다: root 는
# 저장소 밖인데 갈래 디렉터리가 저장소 안을 가리키는 심링크였다). 이 자리를 만드는 것은 래퍼이고
# 운영자가 여기에 링크를 둘 이유가 없으므로, 받지 않는 쪽이 설명이 하나다.
#
# **mode 술어로는 이것을 가를 수 없다**(15U r1 실측): GNU `stat` 은 기본이 `lstat` 이라 심링크 자리에서
# **링크 자신의 mode(777)** 를 낸다. 그래서 앞 판은 심링크를 **우연히** setgid 축에서 막았고, 문면은
# 운영자에게 엉뚱한 자리(setgid)를 가리켰다. 우연을 의도로 바꾸는 것이 이 검사다.
_prod_run_state_not_symlink() {
  [ ! -L "$1" ] || {
    _PROD_RUN_STATE_ERR="${2} 가 심링크다(${1} → $(readlink "$1" 2>/dev/null || echo '?')) — 이 두 층은 래퍼가 만드는 자리이고 링크를 받지 않는다(링크 하나로 붙임의 원천이 저장소 안이나 root 밖으로 간다). 그 링크를 걷고 실제 디렉터리를 둔다(${_PROD_RUN_STATE_RUNBOOK_ARG})"
    return 1
  }
  return 0
}

_prod_run_state_mode() { stat -c '%a' "$1" 2>/dev/null || true; }

# <경로> <무엇> — 그 자리의 gid 가 root 의 gid 와 같은가(D-15V-3).
_prod_run_state_gid_matches_root() {
  local g
  g="$(stat -c '%g' "$1" 2>/dev/null || true)"
  [ -n "$g" ] || { _PROD_RUN_STATE_ERR="${2}의 group 을 읽지 못했다: ${1}"; return 1; }
  [ "$g" = "$_PROD_RUN_STATE_GID" ] || {
    _PROD_RUN_STATE_ERR="${2}의 group 이 ${_PROD_RUN_STATE_ROOT_LABEL} 의 group 과 다르다(${1} gid=${g} ≠ root gid=${_PROD_RUN_STATE_GID}) — 컨테이너는 그 group 으로 원장에 쓴다. 틀린 group 으로 이미 만들어진 자리는 **비트를 다시 세워도 고쳐지지 않는다**(러너가 기동에서 죽고 종료는 1 이다). 'sudo chgrp -R ${_PROD_RUN_STATE_GID} ${_PROD_RUN_STATE_ABS}' 뒤에 다시(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  return 0
}

# ── 실행 상태 root — 붙임의 원천을 묶는다(인자 검사) ──────────────────────────
# `run -v <원천>:<대상>` 의 원천은 **이 root 아래 래퍼가 지은 한 경로**뿐이고, 대상은 래퍼가 박은 고정
# 경로다. 그래서 인자가 할 수 있는 것은 root 를 고르는 것까지다 — 아래가 그 범위를 닫는다.
# **디렉터리를 만들지 않는다** — 만드는 것은 [_prod_run_state_prepare] 이고 자리는 전제 검사 **뒤**다
# (M15/15U r1, cr medium): 거절되는 run 과 **미룬 run** 도 운영자의 root 아래에 자리를 남기지 않는다.
_prod_run_state_root_ok() {
  local raw="$1" mode
  case "$raw" in
    /*) ;;
    *) _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_FLAG} 는 절대 경로다(상대 경로는 부른 자리에 따라 다른 자리를 가리킨다): ${raw}"; return 1 ;;
  esac
  # **`:` 는 붙임 문법이다** — root 에 그 글자가 있으면 `-v` 인자가 둘째 붙임이나 `:ro` 같은 옵션을
  # 실어 붙임의 **뜻**을 바꿀 수 있다. `_prod_config_surface_ok` 는 `config` 출력을 보므로 이 자리를
  # 보지 못한다(그 사실이 이 거절의 사유다 — 「경계로 처리」가 아니라 여기서 닫는다).
  case "$raw" in
    *:*) _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_FLAG} 에 ':' 가 있다 — 그 글자는 docker 의 붙임 문법이라 둘째 붙임·옵션을 만들 수 있다. ':' 없는 자리에 둔다: ${raw}"; return 1 ;;
  esac
  # **만들지 않는다** — 경로를 잘못 대면 상한 회계가 0 에서 다시 서고(러너도 같은 사유로 디렉터리를
  # 만들지 않는다) 운영자는 그것을 알 길이 없다. 소유·권한을 세우는 것은 운영자의 한 번이다.
  [ -d "$raw" ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 가 없거나 디렉터리가 아니다: ${raw} — 만들지 않는다(경로를 잘못 대면 상한 회계가 0 에서 다시 선다). ${_PROD_RUN_STATE_RUNBOOK_ARG} 이 그 자리를 만든다"
    return 1
  }
  _PROD_RUN_STATE_ABS="$(readlink -f "$raw" 2>/dev/null || true)"
  [ -n "$_PROD_RUN_STATE_ABS" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 의 절대 경로를 구하지 못했다: ${raw}"; return 1; }
  _prod_run_state_outside_repository "$_PROD_RUN_STATE_ABS" "$_PROD_RUN_STATE_ROOT_LABEL" "${raw}" || return 1
  case "$_PROD_RUN_STATE_ABS" in
    *:*) _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 의 실경로에 ':' 가 있다 — 붙임 문법이라 받지 않는다: ${_PROD_RUN_STATE_ABS}"; return 1 ;;
  esac
  # **root 도 술어 안이다**(M15/15V D-15V-1 · cr M-1 · vr L-h). 앞 판은 root 에 대해 `-d`·실경로·`:`·
  # 저장소 포함만 보고 **mode 를 한 번도 읽지 않았다.** 그런데 한 층 아래에는 같은 비트 셋을 재고 그
  # 사유를 「그 비트가 group 을 아래로 잇는다」·「쓸 수 있으면 아래 층을 바꿔칠 수 있다」로 적었다 —
  # 두 논증이 **한 층 위에 그대로** 선다.
  #
  # **왜 이것이 거동 축인가**(실측): root 에 setgid 가 없으면 아래 두 층의 group 이 **래퍼의 gid** 로
  # 박히고, 컨테이너(그 이미지의 gid)는 소유자도 group 도 아니라 other(0)로 떨어져 **원장에 쓰지 못하고**
  # 러너가 기동에서 죽는다 — 그 종료는 `1` 이라 러너의 「예외」와 섞인다.
  #
  # **「정확히 2700」으로 조이지 않는다**(과잉 금지) — 필요한 것은 비트 **셋**이고, 운영자가 group
  # 읽기를 여는 것까지 막을 근거가 없다.
  mode="$(_prod_run_state_mode "$_PROD_RUN_STATE_ABS")"
  [ -n "$mode" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 의 권한을 읽지 못했다: ${_PROD_RUN_STATE_ABS}"; return 1; }
  [ "$(( 8#${mode} & 8#2000 ))" -eq $(( 8#2000 )) ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 에 setgid 가 없다(${raw} mode=${mode}) — 그 비트가 group 을 아래 두 층으로 잇는다. 없으면 두 층이 이 래퍼의 group 으로 생겨 컨테이너가 원장에 쓰지 못하고 러너가 기동에서 죽는다(종료 1 — 전제 실패와 섞인다). ${_PROD_RUN_STATE_RUNBOOK_SETUP} 의 'sudo install -d -m 2700 -o \"\$USER\" -g <이미지 gid>' 로 다시 만든다"
    return 1
  }
  [ "$(( 8#${mode: -3} & 8#020 ))" -eq 0 ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 에 group 쓰기가 열려 있다(${raw} mode=${mode}) — 이 자리에 쓸 수 있으면 갈래 디렉터리를 **바꿔칠 수 있고** 그 순간 호출 상한 회계가 0 에서 다시 선다. group 쓰기가 필요한 자리는 **${_PROD_RUN_STATE_LEAF_LABEL} 하나**다(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  [ "$(( 8#${mode: -3} & 8#002 ))" -eq 0 ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 에 other 쓰기가 열려 있다(${raw} mode=${mode}) — 위와 같은 바꿔치기를 누구에게나 허락한다. 'sudo chmod 2700 ${_PROD_RUN_STATE_ABS}' 뒤에 다시(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  # **root 의 gid 는 아래 두 층의 기대값이다**(D-15V-3). 운영자가 선행 단계에서 정한 값이고 `stat` 으로
  # 권한 없이 읽힌다 — 그 값과 두 층의 gid 가 같은지를 생성 뒤에 **등식으로** 잰다(비트의 유무가 아니라
  # 결과를 본다). 「그 gid 가 app 이미지의 gid 인가」는 이미지 조회가 필요해 OPEN 으로 남는다.
  _PROD_RUN_STATE_GID="$(stat -c '%g' "$_PROD_RUN_STATE_ABS" 2>/dev/null || true)"
  [ -n "$_PROD_RUN_STATE_GID" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_LABEL} 의 group 을 읽지 못했다: ${_PROD_RUN_STATE_ABS}"; return 1; }
  return 0
}

# ── 두 층을 만든다 — **전제를 다 지난 뒤에** 부른다 ────────────────────────────
# <갈래 디렉터리 이름> <잎 디렉터리 이름> → `_PROD_RUN_STATE_DIR` 에 잎의 **실경로**를 둔다.
#
# **두 층을 각각 명시적으로 만든다.** `mkdir -p -m <mode>` 의 `-m` 은 **마지막 디렉터리에만** 적용되고
# 중간 디렉터리는 **호출자 umask** 로 만들어진다(실측: umask 0022 → 2755 · 0077 → 2700 · **0000 → 2777**).
# 마지막 꼴이 이 축의 사고다 — 갈래 디렉터리에 other 쓰기가 열리면 **다른 host 계정이 잎을 바꿔칠 수
# 있고**(지운 뒤 새로 만든다) 그 순간 호출 상한 회계가 0 에서 다시 선다.
#
# **`-m` 을 쓰지 않는다 — umask 를 좁힌 부속 셸에서 `mkdir` 한 번씩**(M15/15V D-15V-2). 사유는 **문면과
# 현물을 하나로** 맞추는 것이다. GNU `mkdir -m` 은 `mkdir(2)` 가 요청 모양에 닿지 못한 자리에 **chmod 를
# 한 번 더** 치는데, 커널은 **group 의 비구성원**이 치는 chmod 에서 `S_ISGID` 를 지운다. 운영 구성
# (root 의 group 에 사람이 없다)에서 래퍼 사용자는 바로 그 비구성원이므로 `-m 2770` 으로 만든 잎이
# `770` 이 됐다(실측). 지금은 `mkdir(2)` 의 상속에만 기대어 두 구성 모두에서 `2700`/`2770` 이 나온다.
#
# **모드가 층마다 다른 사유는 실측이다.** 컨테이너는 host 쪽 **조상**을 지나지 않는다 — bind 붙임은
# 데몬(root)이 붙임 시점에 경로를 풀고, 컨테이너 안에서는 붙임 자리부터 권한이 재어진다(실측: 조상이
# 2700 이어도 uid 가 다르고 **gid 만 같은** 컨테이너가 잎에 쓴다 · 음성 대조로 잎이 2700 이면 같은
# 호출이 실패한다). 그래서 **group 쓰기가 필요한 자리는 잎 하나**다. 조상은 `2700`, 잎은 `2770` 이다.
_prod_run_state_prepare() {
  local branch_name="$1" leaf_name="$2" parent leaf mode real
  parent="${_PROD_RUN_STATE_ABS}/${branch_name}"
  leaf="${parent}/${leaf_name}"
  _prod_run_state_not_symlink "$parent" "$_PROD_RUN_STATE_BRANCH_LABEL" || return 1
  # `umask 077` 이면 `mkdir(2)` 가 `0700` 을 내고 부모의 setgid·group 이 커널 상속으로 붙어 `2700` 이
  # 된다 — chmod 가 없으므로 비구성원에게서도 그 비트가 떨어지지 않는다.
  ( umask 077 && mkdir -p "$parent" ) || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_BRANCH_LABEL}를 만들지 못했다: ${parent} — root 의 소유·권한을 본다(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  _prod_run_state_not_symlink "$parent" "$_PROD_RUN_STATE_BRANCH_LABEL" || return 1
  mode="$(_prod_run_state_mode "$parent")"
  [ -n "$mode" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_BRANCH_LABEL}의 권한을 읽지 못했다: ${parent}"; return 1; }
  # **사정거리**: 위 생성이 부모의 비트를 상속하고 root 의 setgid 는 인자 검사가 이미 요구하므로, **새로
  # 만든 경우 이 술어는 늘 참**이다(공허하다). 하중을 받는 것은 **이미 있는 자리**다 — 운영자가 손으로
  # 만들었거나 옛 run 이 남긴 조상. 그 경우의 group 은 비트가 아니라 아래 등식이 잡는다.
  [ "$(( 8#${mode} & 8#2000 ))" -eq $(( 8#2000 )) ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_BRANCH_LABEL}에 setgid 가 없다(${parent} mode=${mode}) — 그 비트가 group 을 ${_PROD_RUN_STATE_LEAF_LABEL}로 잇는다. 없으면 다음 자리가 이 래퍼의 group 으로 생겨 컨테이너가 원장에 쓰지 못한다. 'sudo chmod 2700 ${parent}' 뒤에 다시 — **sudo 가 필요하다**: 이 자리의 group 에 속하지 않은 소유자가 치는 chmod 는 커널이 setgid 를 지운다(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  [ "$(( 8#${mode: -3} & 8#020 ))" -eq 0 ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_BRANCH_LABEL}에 group 쓰기가 열려 있다(${parent} mode=${mode}) — 이 자리에 쓸 수 있으면 ${_PROD_RUN_STATE_LEAF_LABEL}를 **바꿔칠 수 있고** 그 순간 호출 상한 회계가 0 에서 다시 선다. group 쓰기가 필요한 자리는 **${_PROD_RUN_STATE_LEAF_LABEL} 하나**다. 'sudo chmod 2700 ${parent}' 뒤에 다시(setgid 를 함께 되세우려면 sudo 가 필요하다)"
    return 1
  }
  [ "$(( 8#${mode: -3} & 8#007 ))" -eq 0 ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_BRANCH_LABEL}가 other 에 열려 있다(${parent} mode=${mode}) — 위와 같은 바꿔치기를 누구에게나 허락한다. 'sudo chmod 2700 ${parent}' 뒤에 다시"
    return 1
  }
  _prod_run_state_gid_matches_root "$parent" "$_PROD_RUN_STATE_BRANCH_LABEL" || return 1
  _prod_run_state_not_symlink "$leaf" "$_PROD_RUN_STATE_LEAF_LABEL" || return 1
  # `umask 007` — `mkdir(2)` 가 `0770` 을 내고 부모의 setgid·group 이 붙어 `2770` 이 된다(chmod 없음).
  ( umask 007 && mkdir -p "$leaf" ) || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}를 만들지 못했다: ${leaf} — 갈래 디렉터리의 소유·권한을 본다(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  _prod_run_state_not_symlink "$leaf" "$_PROD_RUN_STATE_LEAF_LABEL" || return 1
  mode="$(_prod_run_state_mode "$leaf")"
  [ -n "$mode" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}의 권한을 읽지 못했다: ${leaf}"; return 1; }
  # **이미 있는 자리에는 위 umask 가 적용되지 않는다**(운영자가 손으로 만든 자리 · 옛 run 이 남긴 자리).
  # group 쓰기가 닫혀 있으면 컨테이너가 원장에 쓰지 못한다(음성 대조로 쟀다).
  [ "$(( 8#${mode: -3} & 8#070 ))" -eq $(( 8#070 )) ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}에 group 읽기·쓰기·탐색이 열려 있지 않다(${leaf} mode=${mode} gid=$(stat -c '%g' "$leaf" 2>/dev/null || echo '?')) — 컨테이너는 uid/gid 10001 로 돌고 이 래퍼는 $(id -un) 으로 돈다. 둘이 같은 원장에 쓰는 길은 group 공유뿐이다. 'sudo chmod 2770 ${leaf}' 뒤에 다시(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
    return 1
  }
  [ "$(( 8#${mode: -3} & 8#007 ))" -eq 0 ] || {
    _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}가 other 에 열려 있다(${leaf} mode=${mode}) — 이 자리는 호출 상한 회계를 담는다(지우면 상한이 0 에서 다시 선다). 'sudo chmod 2770 ${leaf}' 뒤에 다시"
    return 1
  }
  _prod_run_state_gid_matches_root "$leaf" "$_PROD_RUN_STATE_LEAF_LABEL" || return 1
  # **만든 뒤 실경로를 다시 본다**(vr M1) — **둘째 겹**이다. 위 인자 검사는 root 의 실경로만 봤으므로,
  # 갈래 디렉터리나 잎 자신이 저장소 안을 가리키는 심링크인 배치에서는 붙는 자리가 저장소 안이 된다
  # (실측). 러너 쪽 같은 가드는 컨테이너 경로가 고정이라 그 배치에서 **아무것도 보지 못하므로** 겹은
  # 래퍼 안에만 둘 수 있다.
  #
  # **위 심링크 거절이 서 있는 동안 이 셋은 발화하지 않는다** — 그렇다고 지우지 않는 이유는 둘이다:
  # ⓐ 이 값(`real`)이 `-v` 에 실리는 **그 경로**다(재는 자리와 붙는 자리를 한 값으로 묶는 규율) ·
  # ⓑ 한 층의 거절이 뚫려도(새 꼴·TOCTOU) 경계 자체는 남는다.
  real="$(readlink -f "$leaf" 2>/dev/null || true)"
  [ -n "$real" ] || { _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}의 실경로를 구하지 못했다: ${leaf}"; return 1; }
  _prod_run_state_outside_repository "$real" "$_PROD_RUN_STATE_LEAF_LABEL" "${leaf}" || return 1
  case "$real" in
    *:*) _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}의 실경로에 ':' 가 있다 — 붙임 문법이라 받지 않는다: ${real}"; return 1 ;;
  esac
  case "$real/" in
    "$_PROD_RUN_STATE_ABS"/*) ;;
    *)
      _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_LEAF_LABEL}의 실경로가 ${_PROD_RUN_STATE_ROOT_LABEL} 밖이다(${leaf} → ${real} · root ${_PROD_RUN_STATE_ABS}) — 심링크로 붙임의 원천을 root 밖으로 옮긴 자리다. 그 심링크를 걷은 뒤 다시"
      return 1 ;;
  esac
  # **붙이는 것은 실경로다** — 재는 자리와 붙는 자리가 같아야 한다(둘째 env 파일의 경로 축과 같은 규율).
  _PROD_RUN_STATE_DIR="$real"
  return 0
}

# ── 실행 상태 root 가 **갈래 디렉터리 자신**이면 거부한다 ──────────────────────
# M16/16A 가 root 를 공고 갈래와 공유하게 만든 뒤(계약 갱신 ③ — 상한 회계는 디렉터리의 시도 원장에서만
# seed 되므로 섞이지 않는다) 남는 오지정 한 꼴이다: 운영자가 `--run-state-root` 를 갈래 디렉터리에
# 겹쳐 대면 `<root>/opening/opening/<주>` 처럼 **한 층 밀린 자리**가 생기고, 그 자리는 표식이 없으므로
# 캠페인이 시작 주부터 다시 걷는다(쿼터 낭비·진도 혼선). 밀린 자리의 조상 모드가 `2700` 이라 root
# 술어(setgid · group/other 쓰기 없음)를 그대로 통과하므로 **막는 층이 없었다.**
#
# **판정을 해소된 경로에서도 한다**(vr r1 F3). 원 인자의 basename 만 보던 앞 판은 `…/opening/.` 과
# `…/opening` 을 가리키는 심링크를 **통과시켰다**(실측: 전자의 basename 은 `.`, 후자는 링크 이름이다).
# 두 겹이다 — 원문은 파일 시스템을 만지기 전에 끊고, 실경로는 그 둘을 닫는다.
#
# 갈래 이름이 **이 배열 하나**다(A-L4 ⓑ — 앞 판은 래퍼 둘에 사본이었다). 갈래가 늘면 이 한 자리가
# 그 사실을 함께 받는다.
# `opening-notice-list` 는 개찰 수집의 **선행 공고 목록** 자리다(M16/16A1b D-2) — 공고 갈래의
# `notice-list/<달>` 과 **다른 갈래**인 사유는 상한 회계다: 선행 호출이 그 달의 원장에 들어가면 주기
# 공고 수집의 일·누적 상한을 먹는다.
# `requirement-fill` 은 면허 요건 갈래다(M17/17I) — 등록부에 없으면 운영자가 `--run-state-root` 를
# 그 자리에 겹쳐 대도 **아무 층도 막지 않는다**(Codex r1 high). 갈래 이름의 자리는 이 배열 하나이고,
# 래퍼가 갖는 것은 자기 상수다 — 둘의 **집합 등식**은 가드가 잰다.
BIDVECTOR_RUN_STATE_BRANCH_DIRS=(notice-list opening opening-notice-list award-list requirement-fill)

_prod_run_state_root_not_branch() { # <원문 root> <해소된 실경로> → 0/1 + `_PROD_RUN_STATE_ERR`
  # **경로를 두 번 풀지 않는다**(cr r2 A-R2-5 · 이 파일의 규율 R-2). 실경로는 [_prod_run_state_root_ok]
  # 이 이미 푼 것(`_PROD_RUN_STATE_ABS`)을 받는다 — 두 해소 **사이에** 심링크가 바뀌면 이 거부는 바뀐
  # 뒤의 이름을 보고 통과하고 다음 술어는 원래 자리를 받는 창이 생긴다. 한 번만 풀면 그 창이 없다.
  local raw="$1" real="$2" b cand
  _PROD_RUN_STATE_ERR=""
  for b in "${BIDVECTOR_RUN_STATE_BRANCH_DIRS[@]}"; do
    for cand in "$(basename -- "${raw%/}")" "${real:+$(basename -- "$real")}"; do
      [ -n "$cand" ] || continue
      if [ "$cand" = "$b" ]; then
        _PROD_RUN_STATE_ERR="${_PROD_RUN_STATE_ROOT_FLAG} 가 갈래 디렉터리를 가리킨다(${raw}$([ -n "$real" ] && [ "$real" != "$raw" ] && printf ' → %s' "$real")) — 그 아래에 또 갈래를 만들면 한 층 밀린 자리가 생겨 조상의 모드·gid 전제가 다른 디렉터리를 가리키고, 표식이 없는 그 자리에서 캠페인이 시작 주부터 다시 걷는다. root 는 갈래들의 **부모**다(${_PROD_RUN_STATE_RUNBOOK_SETUP})"
        return 1
      fi
    done
  done
  return 0
}

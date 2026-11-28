#!/usr/bin/env bash
# M16/16A0 — 6G 표본(개찰 원문 24,000 공고)을 운영 DB 로 옮기는 **단계 스크립트**.
#
#     ./tools/sample-import-6g.sh status
#     ./tools/sample-import-6g.sh <단계> [--yes]
#
# 계약: reports/evidence/m16/16a0/scope.md · 절차: docs/runbook/m16-6g-sample-import.md
#
# **왜 단계형인가**(D-16A0-5). 이 일은 한 번 돌고 되돌리기가 비싸다(운영 DB 쓰기). 한 명령이 전부를
# 하면 중간에 멈춘 자리를 사람이 읽을 수 없고, 다시 돌리면 어디서부터인지도 알 수 없다. 그래서
# 단계마다 **전제를 다시 재고**(앞 단계의 산출이 자리에 있는가) 멱등하다 — 이미 된 단계는 아무것도
# 하지 않고 그 사실을 말한다. `status` 는 **읽기 전용**이다: 디렉터리도 볼륨도 만들지 않는다.
#
# **값을 찍지 않는다.** 접속 문자열·자격 값은 argv 에도 로그에도 오지 않는다 — 사본 DB 는 공개 포트가
# 없는 내부 네트워크의 `trust` 이고(아래 ②), 운영 단계는 운영 래퍼의 통로를 그대로 쓴다.
#
# ① **dev 원본 볼륨에 postgres 를 띄우지 않는다.** 원본(bid-vector-v2-dev-data)은 읽기 전용 마운트로만
#    열고 임시 볼륨에 복사한다. 원본은 6G 수집의 유일한 사본이고 이 slice 는 그것을 바꾸지 않는다.
#
# ② **사본 postgres 는 --internal 네트워크에 있고 포트를 공개하지 않는다.** 그래서 조달청 호출이
#    일어날 수 없다 — 네트워크에 외부로 나가는 길이 없다(구조). 더해 **서비스 키 env 를 주지 않는다**
#    (승격·스냅숏 러너는 KONEPS 를 부르지 않으므로 그 설정을 요구하지도 않는다 — 두 겹).
#
# ③ **6G 실행 상태 디렉터리의 원본을 러너에 붙이지 않는다.** 러너는 그 디렉터리에 **쓴다**
#    (SnapshotExtractionRunner KDoc 「실행 상태 디렉터리는 읽기 전용이 아니다(D-6G-71)」 — 자물쇠를
#    잡고, 원장이 장부보다 앞서 있으면 state.json 을 재동기한다). 읽기 전용으로 붙이면 자물쇠를 **걸 수
#    없어** 러너가 UNLOCKABLE(4)로 거부한다. 그래서 **사본을 원본과 같은 절대 경로에 붙인다**:
#    장부의 자리 표식은 realpath 문자열의 sha256 이므로(RunStateDirectory.directoryId), 컨테이너 안
#    경로가 원본과 같으면 표식이 맞는다. 실측으로 확인한다(단계 runstate-stage).
#
# ④ **반입 집합은 손으로 고르지 않는다**(D-16A0-2). 승격·스냅숏 코드가 읽는 것에서 유도한다 —
#    subset-load 단계의 주석이 그 유도를 적는다. 그 집합이 등식 2 를 지나지 못하면 넓힌다.
#
# 종료 코드: 0 성공 · 2 사용법 · 3 전제 실패 · 4 단계 자신의 실패.

set -o errexit
set -o nounset
set -o pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"

# --- 자리 -------------------------------------------------------------------
# 원본(건드리지 않는다)
DEV_VOLUME="bid-vector-v2-dev-data"
RUN_STATE_SRC="/home/deploy/.local/bid-vector-run-state/m6-6g"

# 이 slice 의 임시 자리 — 이름에 전부 m16-16a0 이 든다(정리 단계가 그 이름으로 찾는다)
NET="m16-16a0-net"
PG_FULL="m16-16a0-pg-full"
PG_SUBSET="m16-16a0-pg-subset"
VOL_FULL="m16-16a0-devcopy"
VOL_SUBSET="m16-16a0-subset"
WORK="${HOME}/.local/bid-vector-m16-16a0"
STAGED_RUN_STATE="${WORK}/runstate/m6-6g"
OUT_FULL="${WORK}/out-full"
OUT_SUBSET="${WORK}/out-subset"
LOGS="${WORK}/logs"

# 사본 DB 의 이름들 — dev 볼륨이 들고 온 값과 같아야 한다(사본이므로 바꿀 수 없다)
FULL_DB="bidvector"
FULL_USER="bidvector"
# 부분집합 DB 는 빈 postgres 에서 새로 세운다 — 접속 사용자가 표 소유자여야
# append-only 트리거가 inserted_at 을 덮지 않는다(D-16A0-3).
SUBSET_DB="bidvector"
SUBSET_USER="postgres"

PG_IMAGE="postgres:16.4"
BUSYBOX_IMAGE="busybox:1.36"

# 스냅숏 추출의 관측 창 — 6G 의 sample-scope.json 이 든 값이다(manifest 기간의 되돌아갈 자리).
SNAPSHOT_FROM="2026-06-11"
SNAPSHOT_TO="2026-10-01"
SNAPSHOT_ID="m16-16a0-rehearsal"

ASSUME_YES=0

# **힙은 인자다 — 실측으로 정한다**(알려진 제한). 승격의 읽기 어댑터
# (JdbcOpeningRawAxisSource.groupRows)는 **승격 축의 적격 행 전부**를 파싱해 공고별 지도에 올린다.
# 6G 규모(적격 행 약 4.1M)에서 6g 힙은 OutOfMemoryError 로 죽는다(실측 2026-11-28). 러너 코드는
# 이 slice 의 범위 밖이라 고치지 않고, **필요한 힙을 재어 적는다** — 운영 승격도 같은 값을 쓴다.
HEAP="${M16_16A0_HEAP:-12g}"

_die() {
  echo "sample-import-6g: $1" >&2
  exit "${2:-4}"
}

_usage() {
  cat >&2 <<'USAGE'
사용법: tools/sample-import-6g.sh <단계> [--yes]

읽기 전용
  status            지금까지의 자리와 수를 낸다 — 아무것도 만들지 않는다

예행(운영 DB 쓰기 0)
  copy-prepare      dev 원본 볼륨(읽기 전용) → 임시 볼륨 사본
  copy-up           내부 네트워크 + 사본 postgres 기동(포트 비공개)
  copy-migrate      release 이미지의 Flyway 로 사본을 판 30 으로 올린다
  runstate-stage    6G 실행 상태 디렉터리를 사본으로 떠 둔다(원본 보존 · 자리 표식 대조)
  promote-full      전수 사본에서 승격 예행
  snapshot-full     전수 사본에서 스냅숏 추출 예행
  subset-up         빈 postgres(부분집합 DB) 기동
  subset-migrate    부분집합 DB 를 판 30 으로 세운다
  subset-load       전수 사본 → 부분집합 DB 로 반입 집합을 COPY(운영 반입의 예행)
  promote-subset    부분집합 사본에서 승격 예행
  snapshot-subset   부분집합 사본에서 스냅숏 추출 예행
  compare           등식 1·2 를 잰다

운영(이번 턴에 돌리지 않는다 — 운영자 지시 뒤)
  prod-backup       tools/db-backup.sh 로 반입 직전 백업
  prod-import       부분집합 DB → 운영 DB 로 같은 COPY
  prod-promote      운영 스택에서 승격 일회 러너
  prod-verify       등식 3·4

정리
  cleanup           임시 컨테이너·볼륨·네트워크를 지운다(작업 디렉터리는 남긴다)
  cleanup-work      작업 디렉터리까지 지운다
USAGE
  exit 2
}

# --- 공통 술어 ---------------------------------------------------------------

_confirm() {
  [ "$ASSUME_YES" -eq 1 ] && return 0
  printf '%s [yes/NO]: ' "$1" >&2
  local answer
  read -r answer || answer=""
  [ "$answer" = "yes" ] || _die "확인을 받지 못했다 — 아무것도 하지 않았다" 3
}

# 작업 디렉터리는 **status 가 아닌 단계만** 만든다(status 는 읽기 전용이다). 로그 리다이렉션이
# 디렉터리보다 먼저 열리므로 단계 안이 아니라 분기 자리에서 만든다.
_ensure_work() { mkdir -p "$LOGS" "$OUT_FULL" "$OUT_SUBSET"; }

_have_container() { [ -n "$(docker ps -aq --filter "name=^$1\$" 2>/dev/null)" ]; }
_running_container() { [ -n "$(docker ps -q --filter "name=^$1\$" 2>/dev/null)" ]; }
_have_volume() { docker volume inspect "$1" >/dev/null 2>&1; }
_have_network() { docker network inspect "$1" >/dev/null 2>&1; }

_release_tag() {
  local tag
  tag="$(cat /var/lib/bidvector-v2/current 2>/dev/null || true)"
  [ -n "$tag" ] || _die "release 태그를 읽지 못했다(/var/lib/bidvector-v2/current)" 3
  case "$tag" in
    rel-*) ;;
    *) _die "release 태그의 꼴이 아니다" 3 ;;
  esac
  docker image inspect "bidvector/app:${tag}" >/dev/null 2>&1 \
    || _die "release app 이미지가 host 에 없다 — 이 단계는 이미지를 내려받지 않는다(--pull never 규율)" 3
  printf '%s' "$tag"
}

# 무거운 docker 작업 앞의 host 점검(전역 CLAUDE.md 규율) — 수집·평가 타이머 창도 함께 본다.
_host_ready() {
  local avail swapfree hhmm
  avail="$(awk '/^MemAvailable:/ {print int($2/1024)}' /proc/meminfo)"
  swapfree="$(awk '/^SwapFree:/ {print int($2/1024)}' /proc/meminfo)"
  [ "${avail:-0}" -ge 6000 ] || _die "available 메모리가 6GB 미만이다(${avail}MB) — 기다린 뒤 다시" 3
  [ "${swapfree:-0}" -ge 2000 ] || _die "swap 여유가 2GB 미만이다(${swapfree}MB) — 기다린 뒤 다시" 3
  hhmm="$(date '+%H%M')"
  # 운영 타이머 창 — 그 사이에 docker 부하를 올리지 않는다(수집 07:10 · 훑기 07:30 ·
  # 평가 커밋 07:35 · relay 07:40 과 그 13 시 짝).
  if { [ "$hhmm" -ge 710 ] && [ "$hhmm" -le 745 ]; } || { [ "$hhmm" -ge 1310 ] && [ "$hhmm" -le 1345 ]; }; then
    _die "운영 타이머 창(07:10~07:45 · 13:10~13:45 KST) 안이다 — 창 밖에서 다시" 3
  fi
}

_psql_full() { docker exec -i "$PG_FULL" psql -v ON_ERROR_STOP=1 -U "$FULL_USER" -d "$FULL_DB" "$@"; }
_psql_subset() { docker exec -i "$PG_SUBSET" psql -v ON_ERROR_STOP=1 -U "$SUBSET_USER" -d "$SUBSET_DB" "$@"; }

_wait_pg() {
  local name="$1" user="$2" i
  for i in $(seq 1 60); do
    if docker exec "$name" pg_isready -q -U "$user" >/dev/null 2>&1; then return 0; fi
    sleep 1
  done
  _die "postgres(${name})가 기한 안에 올라오지 않았다 — 'docker logs ${name}' 를 본다" 4
}

_schema_version_full() { _psql_full -At -c "select coalesce(max(version::numeric)::text,'none') from flyway_schema_history where version is not null" 2>/dev/null || echo unknown; }
_schema_version_subset() { _psql_subset -At -c "select coalesce(max(version::numeric)::text,'none') from flyway_schema_history where version is not null" 2>/dev/null || echo unknown; }

# release 이미지를 사본 DB 에 거는 **유일한 자리**. 네트워크는 내부 전용이고 서비스 키 env 는 주지
# 않는다(머리말 ②). 실행 상태와 출력 디렉터리는 host 에서 붙이고, 컨테이너 안 실행 상태 경로는
# **원본과 같은 절대 경로**다(머리말 ③).
_run_app() {
  local name="$1" host="$2" db="$3" user="$4" out="$5"
  shift 5
  local rel
  rel="$(_release_tag)"
  _have_container "$name" && docker rm -f "$name" >/dev/null
  mkdir -p "$out" "$LOGS"
  # --user: 붙이는 host 디렉터리의 소유자로 돈다. 이미지 기본 사용자(10001)로 돌면 그 자리에 쓸 수
  # 없고, chown 은 sudo 를 요구한다(이 slice 는 sudo 0). 알려진 제한으로 등재한다.
  docker run --rm --name "$name" \
    --pull never \
    --network "$NET" \
    --user "$(id -u):$(id -g)" \
    -v "${STAGED_RUN_STATE}:${RUN_STATE_SRC}" \
    -v "${out}:${out}" \
    -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
    -e "BIDVECTOR_PERSISTENCE_JDBCURL=jdbc:postgresql://${host}:5432/${db}" \
    -e "BIDVECTOR_PERSISTENCE_USERNAME=${user}" \
    -e BIDVECTOR_PERSISTENCE_CREDENTIAL=rehearsal-not-used \
    -e OPERATOR_CREDENTIAL_VALUE=rehearsal-not-used \
    -e BIDVECTOR_EVALUATION_CANDIDATECAP=1 \
    -e "BIDVECTOR_RELEASE_SHA=${rel}" \
    -e SERVER_PORT=18080 \
    -e MANAGEMENT_SERVER_PORT=18081 \
    -e "JDK_JAVA_OPTIONS=-Xmx${HEAP} -XX:+ExitOnOutOfMemoryError" \
    "bidvector/app:${rel}" "$@"
}

# --- 단계: status (읽기 전용) ------------------------------------------------

step_status() {
  echo "== 자리 =="
  printf 'dev 원본 볼륨 %s: %s\n' "$DEV_VOLUME" "$(_have_volume "$DEV_VOLUME" && echo 있음 || echo 없음)"
  printf '6G 실행 상태 원본 %s: %s\n' "$RUN_STATE_SRC" "$([ -d "$RUN_STATE_SRC" ] && echo 있음 || echo 없음)"
  printf '네트워크 %s: %s\n' "$NET" "$(_have_network "$NET" && echo 있음 || echo 없음)"
  printf '전수 사본 볼륨 %s: %s\n' "$VOL_FULL" "$(_have_volume "$VOL_FULL" && echo 있음 || echo 없음)"
  printf '부분집합 볼륨 %s: %s\n' "$VOL_SUBSET" "$(_have_volume "$VOL_SUBSET" && echo 있음 || echo 없음)"
  printf '전수 사본 postgres %s: %s\n' "$PG_FULL" "$(_running_container "$PG_FULL" && echo 기동 || { _have_container "$PG_FULL" && echo 정지 || echo 없음; })"
  printf '부분집합 postgres %s: %s\n' "$PG_SUBSET" "$(_running_container "$PG_SUBSET" && echo 기동 || { _have_container "$PG_SUBSET" && echo 정지 || echo 없음; })"
  printf '작업 디렉터리 %s: %s\n' "$WORK" "$([ -d "$WORK" ] && echo 있음 || echo 없음)"
  printf '실행 상태 사본 %s: %s\n' "$STAGED_RUN_STATE" "$([ -d "$STAGED_RUN_STATE" ] && echo 있음 || echo 없음)"
  if [ -d "$STAGED_RUN_STATE" ] && [ -d "$RUN_STATE_SRC" ]; then
    echo "== 실행 상태 원본 대조(세 파일의 sha256) =="
    local f a b
    for f in sample-list.tsv attempts.jsonl state.json sample-scope.json; do
      a="$(sha256sum "${RUN_STATE_SRC}/${f}" 2>/dev/null | cut -d' ' -f1)"
      b="$(sha256sum "${STAGED_RUN_STATE}/${f}" 2>/dev/null | cut -d' ' -f1)"
      printf '%-20s %s\n' "$f" "$([ -n "$a" ] && [ "$a" = "$b" ] && echo 같음 || echo 다름)"
    done
  fi
  if _running_container "$PG_FULL"; then
    echo "== 전수 사본 =="
    printf 'flyway 최고 판: %s\n' "$(_schema_version_full)"
    _psql_full -c "select 'raw_observation' t, count(*) from raw_observation union all select 'notice', count(*) from notice union all select 'opening_result', count(*) from opening_result union all select 'opening_reserve_price', count(*) from opening_reserve_price order by 1" 2>/dev/null || true
  fi
  if _running_container "$PG_SUBSET"; then
    echo "== 부분집합 사본 =="
    printf 'flyway 최고 판: %s\n' "$(_schema_version_subset)"
    _psql_subset -c "select 'raw_observation' t, count(*) from raw_observation union all select 'notice', count(*) from notice union all select 'opening_result', count(*) from opening_result union all select 'opening_reserve_price', count(*) from opening_reserve_price order by 1" 2>/dev/null || true
  fi
  echo "== 산출 =="
  local d
  for d in "$OUT_FULL" "$OUT_SUBSET"; do
    printf '%s: %s\n' "$d" "$([ -f "${d}/manifest.json" ] && echo 'manifest 있음' || echo 없음)"
  done
}

# --- 단계: 사본 준비 ---------------------------------------------------------

step_copy_prepare() {
  _have_volume "$DEV_VOLUME" || _die "dev 원본 볼륨이 없다: ${DEV_VOLUME}" 3
  if _have_volume "$VOL_FULL"; then
    echo "copy-prepare: 전수 사본 볼륨이 이미 있다 — 아무것도 하지 않았다(다시 뜨려면 cleanup 뒤에)"
    return 0
  fi
  _host_ready
  _confirm "dev 원본 볼륨을 읽기 전용으로 열어 임시 볼륨(${VOL_FULL})에 3.8GB 를 복사한다"
  docker volume create "$VOL_FULL" >/dev/null
  # 원본은 :ro 다 — 이 단계가 원본에 쓰는 길은 없다.
  # postmaster.pid/opts 는 사본에서 지운다(죽은 기동의 흔적이고, 사본의 첫 기동이 복구로 지나간다).
  # pg_hba 를 trust 로 바꾸는 것은 **사본뿐**이다: dev 자격 값을 이 slice 가 다루지 않기 위해서다
  # (내부 네트워크 · 포트 비공개라 접근 경로가 네트워크 안의 컨테이너로 닫힌다).
  docker run --rm --network none \
    -v "${DEV_VOLUME}:/src:ro" -v "${VOL_FULL}:/dst" "$BUSYBOX_IMAGE" sh -eu -c '
      cp -a /src/. /dst/
      rm -f /dst/postmaster.pid /dst/postmaster.opts
      printf "%s\n" "local all all trust" "host all all all trust" > /dst/pg_hba.conf
      chown -R 999:999 /dst
      chmod 700 /dst
    ' || _die "사본 복사가 실패했다 — 임시 볼륨을 지우고 다시(cleanup)" 4
  echo "copy-prepare: 전수 사본 볼륨을 만들었다 — 원본은 읽기 전용으로만 열렸다"
}

step_copy_up() {
  _have_volume "$VOL_FULL" || _die "전수 사본 볼륨이 없다 — copy-prepare 가 먼저다" 3
  _have_network "$NET" || docker network create --internal "$NET" >/dev/null
  if _running_container "$PG_FULL"; then
    echo "copy-up: 사본 postgres 가 이미 돌고 있다"
  else
    _have_container "$PG_FULL" && docker rm -f "$PG_FULL" >/dev/null
    # 포트를 공개하지 않는다 · 내부 네트워크다 — 밖에서 닿는 길이 없다.
    docker run -d --name "$PG_FULL" --network "$NET" \
      -v "${VOL_FULL}:/var/lib/postgresql/data" "$PG_IMAGE" >/dev/null
  fi
  _wait_pg "$PG_FULL" "$FULL_USER"
  echo "copy-up: 사본 postgres 기동 · flyway 최고 판 $(_schema_version_full)"
}

step_copy_migrate() {
  _running_container "$PG_FULL" || _die "사본 postgres 가 돌고 있지 않다 — copy-up 이 먼저다" 3
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다(러너 기동이 그 자리를 요구한다)" 3
  local before
  before="$(_schema_version_full)"
  if [ "$before" = "30" ]; then
    echo "copy-migrate: 이미 판 30 이다 — 아무것도 하지 않았다"
    return 0
  fi
  _host_ready
  _confirm "사본을 판 ${before} 에서 release 이미지의 Flyway 로 올린다(사본만 바뀐다)"
  # **러너 모드를 주지 않는다** — 그러면 ApplicationRunner 가 없어 컨텍스트가 뜨고 곧 닫힌다.
  # Flyway 는 DataSource 빈 생성의 부수효과로 돌므로(PersistenceWiring) 그 기동 하나가 migration 이다.
  _run_app "m16-16a0-app-migrate" "$PG_FULL" "$FULL_DB" "$FULL_USER" "$OUT_FULL" \
    >"${LOGS}/copy-migrate.log" 2>&1 || _die "migration 기동이 실패했다 — ${LOGS}/copy-migrate.log 를 본다" 4
  local after
  after="$(_schema_version_full)"
  [ "$after" = "30" ] || _die "migration 뒤에도 판이 30 이 아니다(${after}) — ${LOGS}/copy-migrate.log" 4
  echo "copy-migrate: 판 ${before} → ${after}"
}

# --- 단계: 실행 상태 사본 ----------------------------------------------------

step_runstate_stage() {
  [ -d "$RUN_STATE_SRC" ] || _die "6G 실행 상태 원본이 없다: ${RUN_STATE_SRC}" 3
  [ -f "${RUN_STATE_SRC}/state.json" ] || _die "실행 상태 원본에 장부가 없다 — 자리를 잘못 댔다" 3
  mkdir -p "$(dirname "$STAGED_RUN_STATE")"
  if [ -d "$STAGED_RUN_STATE" ]; then
    echo "runstate-stage: 실행 상태 사본이 이미 있다 — 아무것도 하지 않았다"
  else
    # **원본은 읽기만** 한다. 러너는 이 디렉터리에 쓰므로(머리말 ③) 원본을 붙이지 않는다.
    cp -a "$RUN_STATE_SRC" "$STAGED_RUN_STATE" \
      || _die "실행 상태 사본을 뜨지 못했다" 4
    # 남은 자물쇠 파일은 사본에서 지운다 — 장부 대상 집합에서 빠지는 이름이라 거부를 만들지 않는다.
    rm -f "${STAGED_RUN_STATE}/run.lock"
  fi
  # **자리 표식 대조** — 장부의 directory_id 는 realpath 문자열의 sha256 이다. 컨테이너 안에서 이
  # 사본이 붙는 경로가 원본과 같으므로 그 값이 맞아야 한다. 맞지 않으면 러너가 기동에서 거부한다.
  local want have
  want="$(printf '%s' "$RUN_STATE_SRC" | sha256sum | cut -d' ' -f1)"
  have="$(python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["directory_id"])' "${STAGED_RUN_STATE}/state.json")"
  [ "$want" = "$have" ] \
    || _die "실행 상태 장부의 자리 표식이 컨테이너 안 경로와 어긋난다 — 그 경로로 붙이면 러너가 거부한다" 3
  echo "runstate-stage: 사본 준비 · 자리 표식 일치(컨테이너 안 경로 ${RUN_STATE_SRC})"
}

# --- 단계: 예행(승격 · 스냅숏) -----------------------------------------------

_promote_on() {
  local label="$1" host="$2" db="$3" user="$4" out="$5"
  _running_container "$host" || _die "${label} postgres 가 돌고 있지 않다" 3
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다" 3
  _host_ready
  _confirm "${label} 사본에서 승격 러너를 돌린다(사본 DB 에 opening_result 를 쓴다)"
  # reference-date: 보존 정책이 1년으로 해소되는 시대의 날짜여야 원문의 적재 시각이 승격의 읽기 창
  # 안에 든다(2026-11-05 개정 — 그 앞 날짜를 주면 90일로 해소된다). 오늘 날짜를 쓴다.
  local ref
  ref="$(date '+%Y-%m-%d')"
  _run_app "m16-16a0-app-promote-${label}" "$host" "$db" "$user" "$out" \
    --bidvector.opening-promote.mode=once \
    --bidvector.opening-promote.run-state-dir="$RUN_STATE_SRC" \
    --bidvector.opening-promote.reference-date="$ref" \
    >"${LOGS}/promote-${label}.log" 2>&1 || _die "승격이 실패했다 — ${LOGS}/promote-${label}.log" 4
  grep -oE 'opening-promote (finished|skipped).*' "${LOGS}/promote-${label}.log" | tail -1 \
    || _die "승격 끝 줄을 찾지 못했다 — ${LOGS}/promote-${label}.log" 4
}

_snapshot_on() {
  local label="$1" host="$2" db="$3" user="$4" out="$5"
  _running_container "$host" || _die "${label} postgres 가 돌고 있지 않다" 3
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다" 3
  _host_ready
  _confirm "${label} 사본에서 스냅숏 추출을 돌린다(DB 는 읽기만 · 산출은 ${out})"
  _run_app "m16-16a0-app-snapshot-${label}" "$host" "$db" "$user" "$out" \
    --bidvector.snapshot-extract.mode=once \
    --bidvector.snapshot-extract.from="$SNAPSHOT_FROM" \
    --bidvector.snapshot-extract.to="$SNAPSHOT_TO" \
    --bidvector.snapshot-extract.output-dir="$out" \
    --bidvector.snapshot-extract.snapshot-id="${SNAPSHOT_ID}-${label}" \
    --bidvector.snapshot-extract.run-state-dir="$RUN_STATE_SRC" \
    >"${LOGS}/snapshot-${label}.log" 2>&1 || _die "스냅숏 추출이 실패했다 — ${LOGS}/snapshot-${label}.log" 4
  grep -oE 'snapshot-extract finished.*' "${LOGS}/snapshot-${label}.log" | tail -1 \
    || _die "추출 끝 줄을 찾지 못했다 — ${LOGS}/snapshot-${label}.log" 4
}

step_promote_full() { _promote_on full "$PG_FULL" "$FULL_DB" "$FULL_USER" "$OUT_FULL"; }
step_snapshot_full() { _snapshot_on full "$PG_FULL" "$FULL_DB" "$FULL_USER" "$OUT_FULL"; }
step_promote_subset() { _promote_on subset "$PG_SUBSET" "$SUBSET_DB" "$SUBSET_USER" "$OUT_SUBSET"; }
step_snapshot_subset() { _snapshot_on subset "$PG_SUBSET" "$SUBSET_DB" "$SUBSET_USER" "$OUT_SUBSET"; }

# --- 단계: 부분집합 DB -------------------------------------------------------

step_subset_up() {
  _have_network "$NET" || docker network create --internal "$NET" >/dev/null
  if _running_container "$PG_SUBSET"; then
    echo "subset-up: 부분집합 postgres 가 이미 돌고 있다"
  else
    _have_volume "$VOL_SUBSET" || docker volume create "$VOL_SUBSET" >/dev/null
    _have_container "$PG_SUBSET" && docker rm -f "$PG_SUBSET" >/dev/null
    docker run -d --name "$PG_SUBSET" --network "$NET" \
      -e POSTGRES_HOST_AUTH_METHOD=trust -e "POSTGRES_DB=${SUBSET_DB}" \
      -v "${VOL_SUBSET}:/var/lib/postgresql/data" "$PG_IMAGE" >/dev/null
  fi
  _wait_pg "$PG_SUBSET" "$SUBSET_USER"
  echo "subset-up: 부분집합 postgres 기동 · flyway 최고 판 $(_schema_version_subset)"
}

step_subset_migrate() {
  _running_container "$PG_SUBSET" || _die "부분집합 postgres 가 돌고 있지 않다 — subset-up 이 먼저다" 3
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다" 3
  local before
  before="$(_schema_version_subset)"
  if [ "$before" = "30" ]; then
    echo "subset-migrate: 이미 판 30 이다 — 아무것도 하지 않았다"
    return 0
  fi
  _host_ready
  _run_app "m16-16a0-app-subset-migrate" "$PG_SUBSET" "$SUBSET_DB" "$SUBSET_USER" "$OUT_SUBSET" \
    >"${LOGS}/subset-migrate.log" 2>&1 || _die "부분집합 migration 이 실패했다 — ${LOGS}/subset-migrate.log" 4
  local after
  after="$(_schema_version_subset)"
  [ "$after" = "30" ] || _die "부분집합 판이 30 이 아니다(${after})" 4
  echo "subset-migrate: 판 ${before} → ${after}"
}

# **반입 집합의 유도**(D-16A0-2 · 머리말 ④). 손으로 축을 고르지 않는다 — 두 러너가 읽는 자리에서
# 나온다.
#
# ⓐ 스냅숏 추출의 원문 질의(JdbcSnapshotSource.OBSERVATION_SQL)는 **축을 가리지 않고** 공고번호 키가
#    있는 모든 원문 행을 읽고, 그 가운데 **표본 해시에 든 공고**의 행만 payload 를 편다(표본 밖은 키만
#    센다). 조립은 상세 축 넷과 **목록 축 둘**을 함께 쓴다(참가자 수·진행 구분은 목록 축에만 있고
#    낙찰방법·분류는 공고 목록 원문에만 있다). → 표본 공고의 **모든 축** 행이 필요하다.
# ⓑ 승격의 원문 질의(JdbcOpeningRawAxisSource.ELIGIBLE_SQL)는 승격 축 넷으로 좁히고 역시 표본 밖은
#    승격하지 않는다. → ⓐ 의 집합이 ⓑ 를 덮는다.
# ⓒ 스냅숏의 canonical 질의(NOTICE_SQL)는 `notice_number = ANY(?)` 로, **차수를 가리지 않는다.**
#    → 표본 공고번호를 가진 notice 행 전부가 필요하다(표본 차수만 넣으면 그 질의가 보는 것과 다르다).
# ⓓ notice·opening_result·opening_reserve_price 는 observation_key 로 raw_observation 을 가리킨다(FK).
#    → ⓒ 가 들이는 notice 행의 부모 원문도 필요하다(ⓐ 가 이미 덮지만 등식으로 확인한다).
#
# 표본 해시는 실행 상태의 sample-list.tsv 다 — DB 가 아니라 그 파일이 표본의 정본이다(D-6G-39).
# 해시 식은 Kotlin NoticeKeyHash.of 의 것을 SQL 로 옮긴 것이고, 24,000/24,000 일치가 그 양성 대조다.
_SUBSET_KEY_SQL="encode(sha256(convert_to(upper(regexp_replace(btrim(payload_fields->>'bidNtceNo'),'\\s+',' ','g'))||'/'||btrim(payload_fields->>'bidNtceOrd'),'UTF8')),'hex')"
_SUBSET_NOTICE_KEY_SQL="encode(sha256(convert_to(notice_number||'/'||notice_round,'UTF8')),'hex')"

_subset_define() {
  # 표본 해시를 전수 사본에 올린다(임시 표) — 멱등이다.
  _psql_full -q <<SQL
CREATE TABLE IF NOT EXISTS m16_16a0_sample_key (key_hash text PRIMARY KEY);
SQL
  if [ "$(_psql_full -At -c 'select count(*) from m16_16a0_sample_key')" != "24000" ]; then
    _psql_full -q -c 'TRUNCATE m16_16a0_sample_key'
    cut -f1 "${STAGED_RUN_STATE}/sample-list.tsv" \
      | _psql_full -q -c "COPY m16_16a0_sample_key (key_hash) FROM STDIN" \
      || _die "표본 해시를 올리지 못했다" 4
  fi
  local n
  n="$(_psql_full -At -c 'select count(*) from m16_16a0_sample_key')"
  [ "$n" = "24000" ] || _die "표본 해시 수가 24000 이 아니다(${n}) — 실행 상태 사본을 본다" 3
  # 유도된 집합을 **표로 굳힌다**(위 ⓐ~ⓓ). 질의를 두 자리에 적지 않기 위해서다 — 반입도 대조도
  # 이 표를 읽는다.
  _psql_full -q <<SQL
DROP TABLE IF EXISTS m16_16a0_notice_key;
CREATE TABLE m16_16a0_notice_key AS
  SELECT n.notice_number, n.notice_round, n.observation_key
    FROM notice n
   WHERE n.notice_number IN (
           SELECT n2.notice_number FROM notice n2
            WHERE ${_SUBSET_NOTICE_KEY_SQL} IN (SELECT key_hash FROM m16_16a0_sample_key));
CREATE INDEX ON m16_16a0_notice_key (observation_key);

DROP TABLE IF EXISTS m16_16a0_obs_key;
CREATE TABLE m16_16a0_obs_key AS
  SELECT r.observation_key
    FROM raw_observation r
   WHERE ${_SUBSET_KEY_SQL} IN (SELECT key_hash FROM m16_16a0_sample_key)
  UNION
  SELECT k.observation_key FROM m16_16a0_notice_key k;
ALTER TABLE m16_16a0_obs_key ADD PRIMARY KEY (observation_key);
SQL
}

step_subset_load() {
  _running_container "$PG_FULL" || _die "전수 사본이 돌고 있지 않다" 3
  _running_container "$PG_SUBSET" || _die "부분집합 postgres 가 돌고 있지 않다" 3
  [ "$(_schema_version_subset)" = "30" ] || _die "부분집합 판이 30 이 아니다 — subset-migrate 가 먼저다" 3
  [ -f "${STAGED_RUN_STATE}/sample-list.tsv" ] || _die "실행 상태 사본이 없다" 3
  local already
  already="$(_psql_subset -At -c 'select count(*) from raw_observation')"
  if [ "${already:-0}" -gt 0 ]; then
    echo "subset-load: 부분집합 DB 에 원문이 이미 ${already} 행 있다 — 아무것도 하지 않았다"
    return 0
  fi
  _host_ready
  _confirm "유도된 반입 집합을 전수 사본에서 부분집합 DB 로 COPY 한다"
  _subset_define
  local n_obs n_notice
  n_obs="$(_psql_full -At -c 'select count(*) from m16_16a0_obs_key')"
  n_notice="$(_psql_full -At -c 'select count(*) from m16_16a0_notice_key')"
  echo "subset-load: 유도된 집합 — 원문 ${n_obs} 행 · notice ${n_notice} 행"
  # **순서가 FK 다**: raw_observation → notice. provenance_authority 는 마이그레이션(V2)이 심으므로
  # 옮기지 않는다. collection_run·notice_audit 는 계약의 범위 밖이다.
  # binary COPY — 두 DB 가 같은 판이라 열 순서·타입이 같고, 텍스트 인코딩을 지나지 않아 바이트가 보존된다.
  # 접속 사용자가 표 소유자라 append-only 트리거가 inserted_at 을 덮지 않는다(D-16A0-3).
  _copy_binary _psql_full "SELECT r.* FROM raw_observation r JOIN m16_16a0_obs_key k USING (observation_key)" raw_observation _psql_subset \
    || _die "원문 COPY 가 실패했다" 4
  _copy_binary _psql_full "SELECT n.* FROM notice n JOIN m16_16a0_notice_key k USING (notice_number, notice_round)" notice _psql_subset \
    || _die "notice COPY 가 실패했다" 4
  echo "subset-load: 끝 — 원문 $(_psql_subset -At -c 'select count(*) from raw_observation') 행 · notice $(_psql_subset -At -c 'select count(*) from notice') 행"
}

# 한 표를 binary COPY 로 옮긴다 — **전송 수단은 이 함수 하나**다. 예행(전수 사본 → 부분집합)과
# 운영 반입(부분집합 → 운영)이 **같은 함수**를 쓴다: 예행이 잰 것과 운영이 하는 것이 같아야 한다.
#
# binary 를 쓰는 이유: 두 DB 가 같은 판이라 열 순서·타입이 같고, 텍스트 인코딩·따옴표 escape 를
# 지나지 않아 jsonb·text 의 바이트가 보존된다.
_copy_binary() {
  local source="$1" query="$2" table="$3" sink="$4"
  "$source" -At -c "COPY (${query}) TO STDOUT (FORMAT binary)" \
    | "$sink" -q -c "COPY ${table} FROM STDIN (FORMAT binary)"
}

# --- 단계: 대조 -------------------------------------------------------------

# 등식 2 의 술어 — 표본 24,000 의 canonical 행 집합을 **키 + 내용 해시**로 접는다. 행 수만 재면
# 값이 달라진 행을 못 본다. 집계 해시는 순서에 무관해야 하므로 행마다 해시를 짓고 정렬해 잇는다.
#
# **created_at·updated_at 을 뺀다** — 그 둘은 DB 가 적재 순간에 now() 로 찍는 칸이라 **두 번의 승격이
# 같은 값을 낼 수 없다**(실측: 제외하지 않으면 두 사본의 해시가 전부 다르고, 빼면 전부 같다). 술어를
# 약하게 만드는 제외가 아니라 측정 대상이 아닌 축을 빼는 것이다. revision 은 **빼지 않는다**: 한 행이
# 두 번 쓰이면 그 값이 올라가므로 해시가 그것을 보아야 한다.
#
# 이 술어의 민감도는 음성 대조로 잰다([_canonical_digest_mutated]) — 24,000 행 가운데 **한 행의 한
# 칸**만 바꿔도 집계 해시가 달라져야 한다. 그 대조가 같은 값을 내면 이 등식은 공허하다.
_CANONICAL_ROW_JSON="to_jsonb(o) - 'created_at' - 'updated_at'"

_canonical_digest() {
  local sink="$1"
  "$sink" -At <<SQL
SELECT 'opening_result ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((${_CANONICAL_ROW_JSON})::text) AS h FROM opening_result o) s
UNION ALL
SELECT 'opening_reserve_price ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((to_jsonb(o) - 'created_at' - 'updated_at')::text) AS h FROM opening_reserve_price o) s;
SQL
}

# 음성 대조 — 첫 행의 참가업체 수만 1 올린 **읽기** 투영의 해시다. 표를 바꾸지 않는다(가드 트리거와
# 싸우지 않는다). 이 값이 baseline 과 같으면 위 등식은 아무것도 재지 않는다.
_canonical_digest_mutated() {
  local sink="$1"
  "$sink" -At <<SQL
WITH base AS (SELECT notice_number, notice_round, ${_CANONICAL_ROW_JSON} AS j FROM opening_result o),
     mutated AS (
       SELECT md5((CASE WHEN row_number() OVER (ORDER BY notice_number, notice_round) = 1
                        THEN j || jsonb_build_object('participant_count', coalesce((j->>'participant_count')::int, 0) + 1)
                        ELSE j END)::text) AS h
         FROM base)
SELECT 'opening_result ' || count(*) || ' ' || md5(string_agg(h, E'\n' ORDER BY h)) FROM mutated;
SQL
}

step_compare() {
  _running_container "$PG_FULL" || _die "전수 사본이 돌고 있지 않다" 3
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다" 3
  echo "== 등식 1 — 예행 승격의 산출 =="
  _psql_full -c "select 'full' side, 'opening_result' t, count(*) from opening_result union all select 'full','opening_reserve_price',count(*) from opening_reserve_price"
  _psql_subset -c "select 'subset' side, 'opening_result' t, count(*) from opening_result union all select 'subset','opening_reserve_price',count(*) from opening_reserve_price"
  echo "== 등식 2a — canonical 행 집합(키 + 내용 해시) =="
  local a b
  a="$(_canonical_digest _psql_full)"
  b="$(_canonical_digest _psql_subset)"
  printf 'full:\n%s\nsubset:\n%s\n' "$a" "$b"
  if [ "$a" = "$b" ]; then
    echo "등식 2a: 같다"
  else
    echo "등식 2a: **다르다** — 부분집합 규칙을 넓힌다(보고서에 사유를 적는다)" >&2
  fi
  echo "-- 음성 대조(한 행의 한 칸만 바꾼 투영) --"
  local m
  m="$(_canonical_digest_mutated _psql_subset)"
  printf 'mutated: %s\n' "$m"
  if [ "$m" = "$(_canonical_digest_mutated _psql_subset)" ] && [ "$m" != "$(printf '%s' "$b" | head -1)" ]; then
    echo "음성 대조: 해시가 달라진다 — 등식 2a 는 공허하지 않다"
  else
    echo "음성 대조: **같다** — 등식 2a 가 아무것도 재지 않는다(술어를 고친다)" >&2
  fi
  echo "== 등식 2b — 스냅숏 산출 checksum =="
  local f
  for f in rows.jsonl sample-list.tsv; do
    printf '%-16s full=%s subset=%s\n' "$f" \
      "$(sha256sum "${OUT_FULL}/${f}" 2>/dev/null | cut -c1-16)" \
      "$(sha256sum "${OUT_SUBSET}/${f}" 2>/dev/null | cut -c1-16)"
  done
  # manifest 는 snapshot_id 를 싣고 그 값이 label 마다 다르므로 **그 칸을 뺀 나머지**를 비교한다.
  for f in manifest.json; do
    printf '%-16s full=%s subset=%s (snapshot id 칸 제외)\n' "$f" \
      "$(python3 -I -c 'import json,sys,hashlib; d=json.load(open(sys.argv[1])); d.pop("snapshot_id",None); print(hashlib.sha256(json.dumps(d,sort_keys=True,ensure_ascii=False).encode()).hexdigest()[:16])' "${OUT_FULL}/${f}" 2>/dev/null)" \
      "$(python3 -I -c 'import json,sys,hashlib; d=json.load(open(sys.argv[1])); d.pop("snapshot_id",None); print(hashlib.sha256(json.dumps(d,sort_keys=True,ensure_ascii=False).encode()).hexdigest()[:16])' "${OUT_SUBSET}/${f}" 2>/dev/null)"
  done
  echo "== 정의상 달라지는 칸 =="
  echo "promote outsideSample · maskedRows · expiredRows / snapshot outsideSample — 표 전체를 세는 칸이다(부분집합에는 표본 밖 행이 없다)"
}

# --- 단계: 운영(이번 턴에 돌리지 않는다) -------------------------------------

PROD_PG="bidvector-v2-prod-postgres-1"
PROD_DIR="/srv/bidvector-v2"
PROD_ENV="/etc/bidvector-v2/prod.env"
PROD_STATE="/var/lib/bidvector-v2/current"
BACKUP_DIR="${WORK}/prod-backup"
BEFORE_FILE="${WORK}/prod-before.txt"

# 운영 접속 이름 — **compose 가 해석한 값**에서 읽고 **찍지 않는다**(계약 위협 모델). env 파일을
# 직접 읽지 않는다.
_prod_names() {
  [ -r "$PROD_STATE" ] || _die "운영 release 상태 파일을 읽을 수 없다" 3
  ( cd "$PROD_DIR" && BIDVECTOR_RELEASE_TAG="$(cat "$PROD_STATE")" docker compose \
      -f docker/compose.yaml -f docker/compose.local-tls.yaml -f docker/compose.prod.yaml \
      --env-file "$PROD_ENV" config --format json 2>/dev/null ) \
    | python3 -I -c 'import json,sys; c=json.load(sys.stdin); e=c["services"]["postgres"]["environment"]; print(e["POSTGRES_USER"]); print(e["POSTGRES_DB"])' \
    || _die "운영 compose 를 해석하지 못했다" 3
}

_psql_prod() {
  local user db
  { read -r user; read -r db; } < <(_prod_names)
  [ -n "$user" ] && [ -n "$db" ] || _die "운영 접속 이름을 읽지 못했다" 3
  docker exec -i "$PROD_PG" psql -v ON_ERROR_STOP=1 -U "$user" -d "$db" "$@"
}

# 운영 타이머가 모두 멈춰 있어야 반입을 시작한다(D-16A0-4). unit 이름은 host 의 것이고 sudo 가
# 필요 없는 조회다.
_prod_timers_idle() {
  local u
  for u in bidvector-collection bidvector-evaluation-commit bidvector-notification-sweep bidvector-notification-relay; do
    [ "$(systemctl is-active "${u}.service" 2>/dev/null || true)" = active ] \
      && _die "운영 unit ${u} 가 돌고 있다 — 끝난 뒤에 다시" 3
  done
  return 0
}

step_prod_backup() {
  mkdir -p "$(dirname "$BACKUP_DIR")"
  if [ -f "${BACKUP_DIR}/manifest.json" ]; then
    echo "prod-backup: 백업이 이미 있다(${BACKUP_DIR}) — 아무것도 하지 않았다"
    return 0
  fi
  _confirm "운영 DB 를 백업한다(tools/db-backup.sh · 산출 ${BACKUP_DIR})"
  "${REPO_ROOT}/tools/db-backup.sh" "$PROD_PG" "$BACKUP_DIR" \
    || _die "백업이 실패했다 — 반입을 시작하지 않는다" 4
  echo "prod-backup: 끝 — 이 백업이 반입의 되돌림 원천이다(rollback.md)"
}

# 운영 반입 — **부분집합 DB 가 원천이다**(예행에서 등식 2 를 지난 그 바이트). 전수 사본을 다시 읽지
# 않는다: 운영에 들어가는 것은 예행이 잰 것과 같아야 한다.
#
# canonical 표(opening_result·opening_reserve_price)는 **옮기지 않는다** — 승격은 운영에서 돈다
# (D-16A0-1). provenance_authority 는 마이그레이션(V2)이 심으므로 옮기지 않는다.
step_prod_import() {
  _running_container "$PROD_PG" || _die "운영 postgres 가 돌고 있지 않다" 3
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다 — 반입 원천이 없다" 3
  [ -f "${BACKUP_DIR}/manifest.json" ] || _die "반입 직전 백업이 없다 — prod-backup 이 먼저다(D-16A0-4)" 3
  [ "$(_psql_prod -At -c 'select coalesce(max(version::numeric)::text,$$none$$) from flyway_schema_history where version is not null')" = "30" ] \
    || _die "운영 판이 30 이 아니다 — 반입을 시작하지 않는다" 3
  _prod_timers_idle
  _host_ready
  # **겹침을 반입 시점에 다시 센다.** 조사 때 0 이었다는 것은 그때의 사실이다 — 0 이 아니면 PK
  # 충돌로 COPY 가 중간에 죽고 반쪽이 남는다.
  local dup_obs dup_notice
  dup_obs="$(_prod_overlap_obs)"
  dup_notice="$(_prod_overlap_notice)"
  [ "$dup_obs" = "0" ] || _die "원문 키가 운영과 ${dup_obs} 건 겹친다 — 반입하지 않는다" 3
  [ "$dup_notice" = "0" ] || _die "공고 키가 운영과 ${dup_notice} 건 겹친다 — 반입하지 않는다" 3
  # 등식 4 의 **반입 전 값**을 남긴다 — 뒤에서 같은 질의로 다시 잰다.
  _prod_before_snapshot >"$BEFORE_FILE"
  echo "prod-import: 반입 전 값을 ${BEFORE_FILE} 에 적었다"
  _confirm "부분집합 DB 의 원문·공고를 운영 DB 로 COPY 한다(운영 DB 쓰기다)"
  # 한 표씩, FK 순서로. 한 표의 COPY 는 한 트랜잭션이라 **표 단위로 전부 또는 전무**다 —
  # 중간에 죽으면 그 표는 반입 전 상태이고, 앞 표는 들어간 채다(그 상태의 처분은 rollback.md).
  _copy_binary _psql_subset "SELECT * FROM raw_observation" raw_observation _psql_prod \
    || _die "원문 COPY 가 실패했다 — rollback.md 의 백업 복원 절차로 간다" 4
  _copy_binary _psql_subset "SELECT * FROM notice" notice _psql_prod \
    || _die "공고 COPY 가 실패했다 — 원문은 들어간 채다. rollback.md 로 간다" 4
  echo "prod-import: 끝 — 다음은 prod-promote"
}

# 겹침은 **운영의 키를 부분집합 DB 로 가져와** 센다(그 반대가 아니다). 운영 쪽은 SELECT 뿐이고,
# 임시 표가 생기는 자리는 버릴 사본이다. 운영 키는 작다(반입 전 1,660 행 규모).
#
# psql 이 **stdin 에서 스크립트를 읽는** 꼴이라 COPY FROM STDIN 이 뒤따르는 줄을 먹는다 —
# 한 세션 안이어야 임시 표가 다음 문장까지 산다.
_prod_overlap_count() {
  local decl="$1" join="$2" select="$3"
  {
    printf 'CREATE TEMP TABLE k(%s);\n' "$decl"
    printf 'COPY k FROM STDIN;\n'
    _psql_prod -At -c "SELECT ${select} FROM ${join}"
    printf '\\.\n'
    printf 'SELECT count(*) FROM %s;\n' "$4"
  } | _psql_subset -At | tail -1
}

_prod_overlap_obs() {
  _prod_overlap_count "observation_key text" "raw_observation" "observation_key" \
    "raw_observation r JOIN k USING (observation_key)"
}

_prod_overlap_notice() {
  _prod_overlap_count "notice_number text, notice_round text" "notice" \
    "notice_number || E'\t' || notice_round" \
    "notice n JOIN k USING (notice_number, notice_round)"
}

# 등식 4 의 양변이 읽는 **한 질의 묶음** — 두 자리에 적지 않는다. 평가 후보 수와 **운영 원래 행의
# 내용 해시**다(반입이 기존 행을 건드리지 않았음을 보이는 축).
_prod_before_snapshot() {
  _psql_prod -At <<'SQL'
SELECT 'candidates ' || count(*) FROM notice WHERE deadline_at > now();
SELECT 'prod_notice ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((to_jsonb(o) - 'created_at' - 'updated_at')::text) AS h FROM notice o) s;
SELECT 'prod_raw ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5(o::text) AS h FROM raw_observation o) s;
SQL
}

step_prod_promote() {
  _running_container "$PROD_PG" || _die "운영 postgres 가 돌고 있지 않다" 3
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다" 3
  [ "$(_psql_prod -At -c 'select count(*) from raw_observation')" -gt 1660 ] \
    || _die "운영에 반입된 원문이 보이지 않는다 — prod-import 가 먼저다" 3
  _prod_timers_idle
  _host_ready
  _confirm "운영 스택에서 승격 일회 러너를 돌린다(운영 DB 에 opening_result 를 쓴다)"
  local rel oneoff ref rc
  rel="$(cat "$PROD_STATE")"
  oneoff="bidvector-v2-prod-app-run-promote"
  ref="$(date '+%Y-%m-%d')"
  [ -z "$(docker ps -aq --filter "name=^${oneoff}\$" 2>/dev/null)" ] \
    || _die "일회 컨테이너 이름 ${oneoff} 가 이미 쓰이고 있다 — 치운 뒤 다시" 3
  # 운영 래퍼와 같은 모양(tools/prod-collection.sh): 같은 compose 파일 셋 · 같은 env 파일 ·
  # release 태그는 상태 파일에서 · --pull never · 일회 이름 고정 · 웹 표면 끔.
  # **서비스 키 env 를 주지 않는다** — 승격은 조달청을 부르지 않는다.
  # **실행 상태는 사본을 원본 경로에 붙인다**(머리말 ③) — 6G 판정의 정본을 러너에 열지 않는다.
  # --user: 붙인 host 디렉터리의 소유자로 돈다(이미지 기본 10001 로는 그 자리에 쓸 수 없고 chown 은
  # sudo 를 요구한다). 알려진 제한.
  rc=0
  ( cd "$PROD_DIR" && BIDVECTOR_RELEASE_TAG="$rel" docker compose \
      -f docker/compose.yaml -f docker/compose.local-tls.yaml -f docker/compose.prod.yaml \
      --env-file "$PROD_ENV" \
      run --rm --no-deps --pull never --name "$oneoff" \
      --user "$(id -u):$(id -g)" \
      -v "${STAGED_RUN_STATE}:${RUN_STATE_SRC}" \
      -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
      -e "JDK_JAVA_OPTIONS=-Xmx${HEAP} -XX:+ExitOnOutOfMemoryError" \
      app \
      --bidvector.opening-promote.mode=once \
      --bidvector.opening-promote.run-state-dir="$RUN_STATE_SRC" \
      --bidvector.opening-promote.reference-date="$ref" ) 2>&1 | tee "${LOGS}/prod-promote.log" || rc=$?
  case "$rc" in
    0) ;;
    2) _die "승격이 INCOMPLETE(2)로 끝났다 — 끝 줄을 읽고 보고한다" 4 ;;
    3) _die "승격이 ALREADY_RUNNING(3)으로 끝났다 — 다른 프로세스가 실행 상태를 쥐고 있다(쓰기 0)" 4 ;;
    4) _die "승격이 UNLOCKABLE(4)로 끝났다 — 실행 상태 사본의 경로·권한을 본다(쓰기 0)" 4 ;;
    *) _die "승격이 예상 밖의 종료 코드 ${rc} 를 냈다" 4 ;;
  esac
  grep -oE 'opening-promote (finished|skipped).*' "${LOGS}/prod-promote.log" | tail -1 \
    || _die "승격 끝 줄을 찾지 못했다" 4
}

step_prod_verify() {
  _running_container "$PROD_PG" || _die "운영 postgres 가 돌고 있지 않다" 3
  [ -f "$BEFORE_FILE" ] || _die "반입 전 값이 없다 — 등식 4 를 잴 수 없다" 3
  echo "== 등식 3 — 운영 == 예행(부분집합) =="
  local p s
  p="$(_canonical_digest _psql_prod)"
  s="$(_canonical_digest _psql_subset)"
  printf 'prod:\n%s\nsubset:\n%s\n' "$p" "$s"
  [ "$p" = "$s" ] && echo "등식 3: 같다" || echo "등식 3: **다르다** — 보고한다" >&2
  echo "== 등식 4 — 운영 무해성 =="
  local before after
  before="$(cat "$BEFORE_FILE")"
  after="$(_prod_before_snapshot)"
  # 후보 수는 같아야 하고(반입분의 마감은 전부 과거다) 운영 **원래** 행의 해시는 변하지 않아야 한다.
  # 반입분이 더해졌으므로 prod_notice·prod_raw 의 **계수는 커진다** — 그래서 두 축을 따로 본다:
  # 후보 수는 등식, 원래 행의 해시는 반입분을 뺀 집합에서 다시 잰다(아래 질의가 그 뺀 집합이다).
  printf 'before:\n%s\nafter:\n%s\n' "$before" "$after"
  local cb ca
  cb="$(printf '%s\n' "$before" | awk '/^candidates /{print $2}')"
  ca="$(printf '%s\n' "$after" | awk '/^candidates /{print $2}')"
  [ "$cb" = "$ca" ] && echo "등식 4a 후보 수: 같다(${cb})" || echo "등식 4a 후보 수: **다르다**(${cb} → ${ca})" >&2
  echo "-- 4b 운영 원래 행의 보존: 반입 집합을 뺀 뒤의 해시 --"
  _prod_original_digest
  echo "-- 4c 공개 health --"
  "${REPO_ROOT}/tools/prod-health.sh" --public || echo "prod-health: 실패 — 보고한다" >&2
}

# 운영에 **원래 있던** 행만의 해시 — 반입한 키를 뺀 집합이다. 반입 전 값(prod-before.txt 의
# prod_raw·prod_notice)과 같아야 한다: 반입 전에는 원래 행이 전부였으므로 그 값이 곧 원래 행의 해시다.
#
# 반입 키를 운영 쪽 **TEMP 표**로 보낸다 — 세션이 끊기면 사라지고 사용자 표를 건드리지 않는다.
# 그 집합이 커서(수백만 키) 반대 방향(운영 행을 사본으로)으로는 잴 수 없다.
_prod_original_digest() {
  {
    printf 'CREATE TEMP TABLE k(observation_key text PRIMARY KEY);\n'
    printf 'COPY k FROM STDIN;\n'
    _psql_subset -At -c 'SELECT observation_key FROM raw_observation'
    printf '\\.\n'
    cat <<'SQL'
SELECT 'prod_raw ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5(o::text) AS h FROM raw_observation o
         WHERE NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = o.observation_key)) s;
SELECT 'prod_notice ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((to_jsonb(o) - 'created_at' - 'updated_at')::text) AS h FROM notice o
         WHERE NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = o.observation_key)) s;
SQL
  } | _psql_prod -At
}

# --- 단계: 정리 -------------------------------------------------------------

step_cleanup() {
  _confirm "이 slice 의 임시 컨테이너·볼륨·네트워크를 지운다(작업 디렉터리와 산출은 남는다)"
  local c
  for c in $(docker ps -aq --filter 'name=^m16-16a0-' 2>/dev/null); do docker rm -f "$c" >/dev/null; done
  _have_volume "$VOL_FULL" && docker volume rm "$VOL_FULL" >/dev/null
  _have_volume "$VOL_SUBSET" && docker volume rm "$VOL_SUBSET" >/dev/null
  _have_network "$NET" && docker network rm "$NET" >/dev/null
  echo "cleanup: 끝 — 남은 m16-16a0 컨테이너 $(docker ps -aq --filter 'name=^m16-16a0-' 2>/dev/null | grep -c '' || true) · 볼륨 $(docker volume ls --format '{{.Name}}' | grep -c '^m16-16a0' || true) · 네트워크 $(docker network ls --format '{{.Name}}' | grep -c '^m16-16a0' || true)"
  echo "cleanup: dev 원본 볼륨과 6G 실행 상태 원본은 건드리지 않았다"
}

step_cleanup_work() {
  _confirm "작업 디렉터리(${WORK})를 지운다 — 예행 산출과 로그가 사라진다"
  rm -rf "$WORK"
  echo "cleanup-work: 끝"
}

# --- 분기 -------------------------------------------------------------------

[ $# -ge 1 ] || _usage
STEP="$1"
shift
while [ $# -gt 0 ]; do
  case "$1" in
    --yes) ASSUME_YES=1 ;;
    --heap)
      shift
      [ $# -ge 1 ] || _usage
      HEAP="$1"
      ;;
    *) _usage ;;
  esac
  shift
done

[ "$STEP" = status ] || _ensure_work

case "$STEP" in
  status) step_status ;;
  copy-prepare) step_copy_prepare ;;
  copy-up) step_copy_up ;;
  copy-migrate) step_copy_migrate ;;
  runstate-stage) step_runstate_stage ;;
  promote-full) step_promote_full ;;
  snapshot-full) step_snapshot_full ;;
  subset-up) step_subset_up ;;
  subset-migrate) step_subset_migrate ;;
  subset-load) step_subset_load ;;
  promote-subset) step_promote_subset ;;
  snapshot-subset) step_snapshot_subset ;;
  compare) step_compare ;;
  prod-backup) step_prod_backup ;;
  prod-import) step_prod_import ;;
  prod-promote) step_prod_promote ;;
  prod-verify) step_prod_verify ;;
  cleanup) step_cleanup ;;
  cleanup-work) step_cleanup_work ;;
  *) _usage ;;
esac

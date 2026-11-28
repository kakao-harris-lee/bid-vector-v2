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
#    일어날 수 없다 — 그 네트워크에 **인터넷으로 나가는 길이 없다**(구조). 더해 **서비스 키 env 를
#    주지 않는다**(승격·스냅숏 러너는 KONEPS 를 부르지 않으므로 그 설정을 요구하지도 않는다 — 두 겹).
#    **host 의 로컬 프로세스에 대한 보호는 아니다**(cr L-8) — 그 축은 uid 가 진다.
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
# **명령 치환·프로세스 치환 안으로 errexit 를 물린다**(vr M-1 · cr L-1). 없으면 `$(…)` 안의
# 파이프라인에서 bash 가 errexit 를 끄고, 운영 질의가 실패해도 그룹이 계속 돌아 **빈 결과가 「0」으로
# 읽힌다** — 겹침 가드가 그 자리에서 공허하게 통과했다.
shopt -s inherit_errexit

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
# 6G 실행 상태 **원본**의 지문 기준선 — `status` 가 「원본이 바뀌었는가」를 이것과 견준다(cr M-7).
RUN_STATE_BASELINE="${WORK}/runstate-src.sha256"
# 등식 2 가 **전부 섰다**는 표식 — `prod-import` 가 이것을 요구한다(cr M-1).
COMPARE_OK="${WORK}/compare.ok"

# 사본 DB 의 이름들 — dev 볼륨이 들고 온 값과 같아야 한다(사본이므로 바꿀 수 없다)
FULL_DB="bidvector"
FULL_USER="bidvector"
# 부분집합 DB 는 빈 postgres 에서 새로 세운다 — 접속 사용자가 표 소유자여야
# append-only 트리거가 inserted_at 을 덮지 않는다(D-16A0-3).
SUBSET_DB="bidvector"
SUBSET_USER="postgres"

# **digest 를 compose 와 같은 값으로 핀한다**(cr N-5). `docker/compose.yaml` 이 같은 태그를
# digest 로 핀하고 그 사유가 「두 대역이 다른 postgres 버전으로 갈라지지 않는다」다 — 예행 사본이
# 운영과 다른 판으로 서면 판 비교와 전송의 전제가 조용히 달라진다.
PG_IMAGE="postgres:16.4@sha256:e62fbf9d3e2b49816a32c400ed2dba83e3b361e6833e624024309c35d334b412"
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

# **컨테이너 메모리 한도 — 힙보다 커야 한다**(vr B-1 = cr H-1, 실측).
# 운영 승격은 `docker compose run` 으로 **app 서비스 정의에서** 일회 컨테이너를 만들고 그 정의의
# `mem_limit` 을 그대로 물려받는다(실측: 운영 app 컨테이너의 cgroup 한도 2 GiB). `-Xmx12g` 를 줘도
# cgroup 이 그 한도에서 **커널 SIGKILL** 로 죽이며 그것은 Java `OutOfMemoryError` 가 아니라 137 이라
# `-XX:+ExitOnOutOfMemoryError` 도 발화하지 못한다. 그래서 **그 한 호출에만** 한도를 올린다 —
# host 셸 env 가 compose 의 `--env-file` 보간을 이기므로 release 태그를 넘기는 그 자리에 한 칸 더 둔다.
# **예행도 같은 한도 아래에서 돈다**(`_run_app` 의 `--memory`): 예행이 잰 모양과 운영이 도는 모양이
# 같아야 한다는 것이 이 slice 의 전제이고, 앞 판은 예행에 한도가 **없어** 그 축을 재지 못했다.
# 값은 힙 + JVM 부대 비용(메타스페이스·코드 캐시·GC·스택·네이티브 버퍼)이다.
PROMOTE_MEM="${M16_16A0_PROMOTE_MEM:-14g}"

# `cleanup-work` 가 운영 백업을 지우려면 이 플래그가 있어야 한다(cr L-3).
ALLOW_BACKUP_DELETE=0

# **원문이 들어간 뒤의 실패는 그 사실을 함께 말한다**(vr R2-H1). 말하지 않으면 운영자가 「아무것도
# 안 들어갔다」로 읽고 재실행하거나 백업을 지운다. `IMPORT_RAW_DONE` 은 원문 표가 커밋된 뒤 선다.
IMPORT_RAW_DONE=0
_die() {
  echo "sample-import-6g: $1" >&2
  exit "${2:-4}"
}

# **경고를 EXIT 한 자리로 모은다**(cr R3-5 · vr R3-L2). `_die` 안에만 두었던 동안 ⓐ 신호 경로와
# ⓑ `inherit_errexit` 로 맨 `exit 1` 이 되는 대입 자리가 그 경고를 내지 않았다 — 원문이 이미 들어간
# 상태에서 침묵이다. 성공(0)에는 찍지 않는다.
_import_warn() {
  [ "${IMPORT_RAW_DONE}" -eq 1 ] || return 0
  echo "sample-import-6g: **원문 표는 이미 운영에 들어갔다**(append-only — 지울 수 없다). 백업을 지우지 말 것 — 그 백업이 유일한 되돌림 원천이다(rollback.md §2)." >&2
}

_usage() {
  cat >&2 <<'USAGE'
사용법: tools/sample-import-6g.sh <단계> [--yes] [--heap <크기>] [--promote-mem <크기>]

  --yes               확인을 묻지 않는다(비대화)
  --heap <크기>       승격·스냅숏 JVM 의 -Xmx (기본 12g — 6G 규모에서 6g 는 OOM 이다)
  --promote-mem <크기> 컨테이너 메모리 한도 (기본 14g — 힙보다 커야 한다. 운영 일회 호출도 같은 값)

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

운영(운영자 지시 뒤 · **반입 트리의 사본으로** 돌린다: /srv/bidvector-v2/tools/…)
  prod-backup       tools/db-backup.sh 로 반입 직전 백업(신선도까지 본다)
  prod-run          **정상 경로** — 한 잠금 안에서 import → promote → verify
  prod-import       (재개용) 부분집합 DB → 운영 DB
  prod-promote      (재개용) 운영 스택에서 승격 일회 러너
  prod-verify       (재개용) 등식 3·4 — 어긋나면 4 · 판정 불가면 5

정리
  cleanup           임시 컨테이너·볼륨·네트워크를 지운다(작업 디렉터리는 남긴다)
  cleanup-work      작업 디렉터리까지 지운다 [--delete-prod-backup 이 있어야 백업을 지운다]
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
# mode 700 — 이 자리가 운영 DB 전체 덤프와 마스킹 전 스냅숏 행을 담는다(cr L-7). 조상
# (`~/.local`)이 700 이라 오늘 노출은 없으나, 이 자리만 이웃과 mode 가 다를 이유가 없다.
_ensure_work() {
  mkdir -p "$LOGS" "$OUT_FULL" "$OUT_SUBSET"
  chmod 700 "$WORK"
}

_have_container() { [ -n "$(docker ps -aq --filter "name=^$1\$" 2>/dev/null)" ]; }
_running_container() { [ -n "$(docker ps -q --filter "name=^$1\$" 2>/dev/null)" ]; }
_have_volume() { docker volume inspect "$1" >/dev/null 2>&1; }
_have_network() { docker network inspect "$1" >/dev/null 2>&1; }

# **상태를 돌려주고 호출자가 죽는다**(cr L-1). 이 함수는 `$(…)` 안에서 불리므로 안의 `_die` 는
# 서브셸만 죽였고, `||` 의 왼쪽에 있으면 errexit 가 억제되어 함수가 **계속 돌아** 빈 태그로
# `bidvector/app:` 를 걸었다. 지금은 사유를 `_RELEASE_TAG_ERR` 에 담고 비-0 을 돌려준다.
_RELEASE_TAG=""
_RELEASE_TAG_ERR=""
_release_tag_ok() {
  local tag
  _RELEASE_TAG=""
  _RELEASE_TAG_ERR=""
  tag="$(cat /var/lib/bidvector-v2/current 2>/dev/null || true)"
  if [ -z "$tag" ]; then
    _RELEASE_TAG_ERR="release 태그를 읽지 못했다(/var/lib/bidvector-v2/current)"
    return 1
  fi
  case "$tag" in
    rel-*) ;;
    *)
      _RELEASE_TAG_ERR="release 태그의 꼴이 아니다"
      return 1
      ;;
  esac
  if ! docker image inspect "bidvector/app:${tag}" >/dev/null 2>&1; then
    _RELEASE_TAG_ERR="release app 이미지가 host 에 없다 — 이 단계는 이미지를 내려받지 않는다(--pull never 규율)"
    return 1
  fi
  _RELEASE_TAG="$tag"
}

# busybox·postgres 도 **내려받지 않는다**(cr L-9). 앞 판은 release 이미지에만 `--pull never` 를 걸어,
# 차가운 host 에서 이 셋이 조용히 레지스트리로 나갔다 — 운영자가 로컬 작업이라 믿는 단계에서.
_require_image() {
  docker image inspect "$1" >/dev/null 2>&1 \
    || _die "이미지가 host 에 없다: $1 — 이 스크립트는 내려받지 않는다. 'docker pull $1' 을 먼저 돌린 뒤 다시" 3
}

# `<수>g`·`<수>m` 을 MB 로 — 문턱을 상수로 두지 않기 위해서다(cr M-5 = vr M-3).
_mem_mb() {
  local v="$1"
  case "$v" in
    *g | *G) echo $(( ${v%[gG]} * 1024 )) ;;
    *m | *M) echo "${v%[mM]}" ;;
    *) _die "메모리 값의 꼴을 모른다(<수>g 또는 <수>m): ${v}" 2 ;;
  esac
}

# 무거운 docker 작업 앞의 host 점검(전역 CLAUDE.md 규율) — 수집·평가 타이머 창도 함께 본다.
#
# **문턱은 상수가 아니라 이 run 이 요구하는 한도의 함수다**(cr M-5 = vr M-3). 앞 판은 6 GB 상수였고
# 그 아래에서 12 GiB 힙을 띄웠다 — 이 host 의 기록된 사고가 「earlyoom 이 java 를 먼저 죽인다」이고
# 전역 규율이 그 사유로 있다. 인자 `need_mem` 이 있으면 그 값 + 여유를 요구한다.
_host_ready() {
  # `prod-run` 이 맨 앞에서 가장 엄한 전제를 이미 쟀다 — 하위 단계는 재평가하지 않는다(cr R3-1).
  [ "${PROD_RUN_PRECHECKED:-0}" -eq 1 ] && return 0
  local need="${1:-}" minutes="${2:-0}" avail swapfree floor=6000 i probe
  avail="$(awk '/^MemAvailable:/ {print int($2/1024)}' /proc/meminfo)"
  swapfree="$(awk '/^SwapFree:/ {print int($2/1024)}' /proc/meminfo)"
  if [ -n "$need" ]; then
    floor=$(( $(_mem_mb "$need") + 2048 ))
  fi
  [ "${avail:-0}" -ge "$floor" ] \
    || _die "available 메모리가 ${floor}MB 미만이다(${avail}MB) — 이 단계는 컨테이너 한도 ${need:-없음} 를 쓴다. 기다린 뒤 다시" 3
  [ "${swapfree:-0}" -ge 2000 ] || _die "swap 여유가 2GB 미만이다(${swapfree}MB) — 기다린 뒤 다시" 3
  # 운영 타이머 창 — 그 사이에 docker 부하를 올리지 않는다(수집 07:10 · 훑기 07:30 ·
  # 평가 커밋 07:35 · relay 07:40 과 그 13 시 짝).
  #
  # **합산 소요만큼 앞을 본다**(cr R3-1 ⓑ). 시작 시각만 보던 동안 06:55 에 시작한 `prod-run` 이
  # 커밋을 끝낸 뒤 07:10 에 걸렸다. `minutes` 가 0 이면 시작 시각만 본다(개별 단계).
  for i in $(seq 0 "$minutes"); do
    probe="$(date -d "+${i} minutes" '+%H%M')"
    if { [ "$probe" -ge 710 ] && [ "$probe" -le 745 ]; } || { [ "$probe" -ge 1310 ] && [ "$probe" -le 1345 ]; }; then
      _die "앞으로 ${minutes} 분 안에 운영 타이머 창(07:10~07:45 · 13:10~13:45 KST)이 든다(+${i} 분 = ${probe}) — 창 밖에서 다시" 3
    fi
  done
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
  _release_tag_ok || _die "$_RELEASE_TAG_ERR" 3
  rel="$_RELEASE_TAG"
  _have_container "$name" && docker rm -f "$name" >/dev/null
  mkdir -p "$out" "$LOGS"
  # --user: 붙이는 host 디렉터리의 소유자로 돈다. 이미지 기본 사용자(10001)로 돌면 그 자리에 쓸 수
  # 없고, chown 은 sudo 를 요구한다(이 slice 는 sudo 0). 알려진 제한으로 등재한다.
  docker run --rm --name "$name" \
    --pull never \
    --network "$NET" \
    --memory "$PROMOTE_MEM" \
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
  # **원본의 검출기는 기준선과의 대조다**(cr M-7) — 사본과의 대조가 아니다. 러너는 사본에 쓰므로
  # 사본과의 차이는 첫 승격 뒤 정상 상태가 되고, 그 출력은 원본에 대해 아무것도 말하지 않는다.
  if [ -f "$RUN_STATE_BASELINE" ]; then
    echo "== 6G 실행 상태 원본 ↔ 착수 기준선 =="
    if ( cd "$RUN_STATE_SRC" && sha256sum --quiet -c "$RUN_STATE_BASELINE" >/dev/null 2>&1 ); then
      echo "원본: 기준선과 같다(네 파일 + 자물쇠)"
    else
      echo "원본: **기준선과 다르다** — 아래가 어긋난 파일이다" >&2
      ( cd "$RUN_STATE_SRC" && sha256sum --quiet -c "$RUN_STATE_BASELINE" 2>&1 | command grep -v ': OK$' ) || true
    fi
  else
    echo "== 6G 실행 상태 원본: 기준선이 없다(runstate-stage 가 먼저다) =="
  fi
  if [ -d "$STAGED_RUN_STATE" ]; then
    echo "== 실행 상태 사본의 장부 네 파일 ↔ 원본(사본은 러너가 쓴다 — 다름이 정상일 수 있다) =="
    local f a b
    for f in sample-list.tsv attempts.jsonl state.json sample-scope.json; do
      a="$(sha256sum "${RUN_STATE_SRC}/${f}" 2>/dev/null | cut -d' ' -f1 || true)"
      b="$(sha256sum "${STAGED_RUN_STATE}/${f}" 2>/dev/null | cut -d' ' -f1 || true)"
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

# 사본이 **끝났는가**를 가리는 표식 — 볼륨의 존재가 아니다(cr M-6). 볼륨은 복사 **전에** 생기므로,
# 복사 도중 끊긴 뒤의 다음 실행이 「이미 있다」고 말하고 `copy-up` 이 **찢어진 PGDATA 위에** postgres
# 를 띄웠다. 그 반쪽은 보통보다 아프다: 부분집합은 전수 사본에서 적재되므로 행이 빠진 전수 사본은
# 등식 2a 의 **양변을 함께** 작게 만들고, 그 등식은 구조적으로 그것을 볼 수 없다.
# 표식은 busybox 스크립트의 **마지막 동작**으로 쓴다.
COPY_DONE_MARK="m16-16a0-copy-complete"

step_copy_prepare() {
  _have_volume "$DEV_VOLUME" || _die "dev 원본 볼륨이 없다: ${DEV_VOLUME}" 3
  _require_image "$BUSYBOX_IMAGE"
  if _have_volume "$VOL_FULL"; then
    if docker run --rm --pull never --network none -v "${VOL_FULL}:/dst:ro" "$BUSYBOX_IMAGE" \
      test -f "/dst/${COPY_DONE_MARK}" 2>/dev/null; then
      echo "copy-prepare: 전수 사본이 이미 완료 표식을 들고 있다 — 아무것도 하지 않았다"
      return 0
    fi
    _die "전수 사본 볼륨이 있는데 완료 표식이 없다 — 끊긴 사본이다. 'cleanup' 으로 지운 뒤 다시(그 위에 postgres 를 띄우면 안 된다)" 3
  fi
  _host_ready
  _confirm "dev 원본 볼륨을 읽기 전용으로 열어 임시 볼륨(${VOL_FULL})에 3.8GB 를 복사한다"
  docker volume create "$VOL_FULL" >/dev/null
  # 원본은 :ro 다 — 이 단계가 원본에 쓰는 길은 없다.
  # postmaster.pid/opts 는 사본에서 지운다(죽은 기동의 흔적이고, 사본의 첫 기동이 복구로 지나간다).
  # pg_hba 를 trust 로 바꾸는 것은 **사본뿐**이다: dev 자격 값을 이 slice 가 다루지 않기 위해서다
  # (내부 네트워크 · 포트 비공개라 접근 경로가 네트워크 안의 컨테이너로 닫힌다).
  docker run --rm --pull never --network none \
    -v "${DEV_VOLUME}:/src:ro" -v "${VOL_FULL}:/dst" -e "MARK=${COPY_DONE_MARK}" "$BUSYBOX_IMAGE" sh -eu -c '
      cp -a /src/. /dst/
      rm -f /dst/postmaster.pid /dst/postmaster.opts
      printf "%s\n" "local all all trust" "host all all all trust" > /dst/pg_hba.conf
      chown -R 999:999 /dst
      chmod 700 /dst
      : > "/dst/${MARK}"
    ' || _die "사본 복사가 실패했다 — 임시 볼륨을 지우고 다시(cleanup)" 4
  echo "copy-prepare: 전수 사본 볼륨을 만들었다 — 원본은 읽기 전용으로만 열렸다"
}

step_copy_up() {
  _have_volume "$VOL_FULL" || _die "전수 사본 볼륨이 없다 — copy-prepare 가 먼저다" 3
  _require_image "$PG_IMAGE"
  _have_network "$NET" || docker network create --internal "$NET" >/dev/null
  if _running_container "$PG_FULL"; then
    echo "copy-up: 사본 postgres 가 이미 돌고 있다"
  else
    _have_container "$PG_FULL" && docker rm -f "$PG_FULL" >/dev/null
    # 포트를 공개하지 않는다 · `--internal` 이라 **저장소 밖(인터넷)으로 나가는 길이 없다**.
    # **host 의 로컬 프로세스는 막지 않는다**(cr L-8 — 주장을 그 폭으로 좁힌다): bridge 주소가
    # 그 서브넷 안이라 host 에서 5432 에 닿을 수 있고, 사본의 `pg_hba` 는 `trust` 다. 실제 보호는
    # 「이 자리의 모든 것이 dev 볼륨을 이미 소유한 uid 로 돈다」는 쪽이다.
    docker run -d --name "$PG_FULL" --network "$NET" \
      --pull never -v "${VOL_FULL}:/var/lib/postgresql/data" "$PG_IMAGE" >/dev/null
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
  _host_ready "$PROMOTE_MEM"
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
  if [ -f "$RUN_STATE_BASELINE" ]; then
    echo "runstate-stage: 실행 상태 사본이 이미 완료 표식(기준선)을 들고 있다 — 아무것도 하지 않았다"
  else
    # 끊긴 사본 위에 덧쓰지 않는다(cr M-6 과 같은 축) — 기준선이 없으면 사본을 다시 뜬다.
    rm -rf "$STAGED_RUN_STATE"
    # **원본은 읽기만** 한다. 러너는 이 디렉터리에 쓰므로(머리말 ③) 원본을 붙이지 않는다.
    cp -a "$RUN_STATE_SRC" "$STAGED_RUN_STATE" \
      || _die "실행 상태 사본을 뜨지 못했다" 4
    # 남은 자물쇠 파일은 사본에서 지운다 — 장부 대상 집합에서 빠지는 이름이라 거부를 만들지 않는다.
    rm -f "${STAGED_RUN_STATE}/run.lock"
    # **원본의 지문을 기준선으로 남긴다**(cr M-7). `status` 가 원본 ↔ 사본을 견주던 동안 그 출력은
    # 첫 승격 뒤 「다름」이 정상이 되어 **원본의 검출기이기를 그만뒀다**(러너는 사본에 쓴다). 기준선이
    # 있으면 원본 ↔ 기준선이 그 자리를 영구히 진다. 이 파일을 쓰는 것이 사본 완료 표식이기도 하다.
    ( cd "$RUN_STATE_SRC" && sha256sum -- * ) >"${RUN_STATE_BASELINE}.staged" \
      || _die "실행 상태 원본의 지문을 뜨지 못했다" 4
    mv "${RUN_STATE_BASELINE}.staged" "$RUN_STATE_BASELINE"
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
  _host_ready "$PROMOTE_MEM"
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
  _host_ready "$PROMOTE_MEM"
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
  _require_image "$PG_IMAGE"
  _have_network "$NET" || docker network create --internal "$NET" >/dev/null
  if _running_container "$PG_SUBSET"; then
    echo "subset-up: 부분집합 postgres 가 이미 돌고 있다"
  else
    _have_volume "$VOL_SUBSET" || docker volume create "$VOL_SUBSET" >/dev/null
    _have_container "$PG_SUBSET" && docker rm -f "$PG_SUBSET" >/dev/null
    docker run -d --name "$PG_SUBSET" --network "$NET" \
      -e POSTGRES_HOST_AUTH_METHOD=trust -e "POSTGRES_DB=${SUBSET_DB}" \
      --pull never -v "${VOL_SUBSET}:/var/lib/postgresql/data" "$PG_IMAGE" >/dev/null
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
  _host_ready "$PROMOTE_MEM"
  # 다른 단계와 같은 꼴로 확인을 받는다(vr L-3 — 이 단계만 빠져 있었다).
  _confirm "부분집합 DB 를 판 ${before} 에서 판 30 으로 올린다(사본만 바뀐다)"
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
#
# **해시 식은 Kotlin `NoticeNumber.canonicalOf` 를 축어로 옮긴 것이다**(vr L-1 정정). 앞 판은
# 「옮긴 것」이라 적고 두 자리가 달랐다 — 공백 런을 `' '` 로 바꿨는데 Kotlin 은 `'-'` 이고,
# `upper()` 는 로케일을 보는데 Kotlin 은 **ASCII `a`~`z` 만** 올린다. 지금은 `translate` 로 ASCII 만
# 올리고 `'-'` 로 바꾸며, `btrim` 도 공백류 전부를 깎는다(Kotlin `trim()` 과 같은 폭).
# 이 자료에서 두 식이 다른 키를 내는 행은 **0** 이고(전수 4,314,305 행 실측) 표본 양성 대조도
# 24,000/24,000 그대로다 — 즉 이 정정은 반입 집합을 바꾸지 않는다.
_CANON_SQL_PREFIX="regexp_replace(translate(btrim("
_CANON_SQL_SUFFIX=", E' \\t\\n\\r\\f\\v'), 'abcdefghijklmnopqrstuvwxyz', 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'), '[[:space:]]+', '-', 'g')"
_SUBSET_KEY_SQL="encode(sha256(convert_to(${_CANON_SQL_PREFIX}payload_fields->>'bidNtceNo'${_CANON_SQL_SUFFIX}||'/'||btrim(payload_fields->>'bidNtceOrd'),'UTF8')),'hex')"
# `notice` 쪽 값은 **이미 canonical** 이다(적재가 `NoticeNumber.of` 를 지났다) — 다시 정규화하지 않는다.
_SUBSET_NOTICE_KEY_SQL="encode(sha256(convert_to(notice_number||'/'||notice_round,'UTF8')),'hex')"

_subset_define() {
  # **표본 크기는 그 파일이 말한다**(cr L-10) — 상수 24000 을 두 자리에 적지 않는다.
  local want n
  want="$(command grep -c '' "${STAGED_RUN_STATE}/sample-list.tsv")"
  [ "${want:-0}" -gt 0 ] || _die "확정 표본 파일이 비었다 — 실행 상태 사본을 본다" 3
  # 표본 해시를 전수 사본에 올린다(임시 표) — 멱등이다.
  _psql_full -q <<SQL
CREATE TABLE IF NOT EXISTS m16_16a0_sample_key (key_hash text PRIMARY KEY);
SQL
  if [ "$(_psql_full -At -c 'select count(*) from m16_16a0_sample_key')" != "$want" ]; then
    _psql_full -q -c 'TRUNCATE m16_16a0_sample_key'
    cut -f1 "${STAGED_RUN_STATE}/sample-list.tsv" \
      | _psql_full -q -c "COPY m16_16a0_sample_key (key_hash) FROM STDIN" \
      || _die "표본 해시를 올리지 못했다" 4
  fi
  n="$(_psql_full -At -c 'select count(*) from m16_16a0_sample_key')"
  [ "$n" = "$want" ] \
    || _die "올린 표본 해시 수가 파일의 줄 수와 다르다(${n} ≠ ${want}) — 중복 키이거나 사본이 잘렸다" 3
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
  # 접속 사용자가 표 소유자라 append-only 트리거가 inserted_at 을 덮지 않는다(D-16A0-3).
  _copy_table full "SELECT r.* FROM raw_observation r JOIN m16_16a0_obs_key k USING (observation_key)" \
    "$n_obs" raw_observation subset "subset-raw"
  _copy_table full "SELECT n.* FROM notice n JOIN m16_16a0_notice_key k USING (notice_number, notice_round)" \
    "$n_notice" notice subset "subset-notice"
  echo "subset-load: 끝 — 원문 $(_psql_subset -At -c 'select count(*) from raw_observation') 행 · notice $(_psql_subset -At -c 'select count(*) from notice') 행"
}

# **마스킹 전 덤프를 어느 경로에서도 남기지 않는다**(cr N-2 · vr R2-L4). 앞 판은 성공 경로에만 정리가
# 있어 ⓐ 적재 스크립트 `docker cp` 실패 ⓑ 적재 실패 ⓒ 신호에서 **host 와 운영 컨테이너 둘 다**에
# 덤프가 남았고, `cleanup`·`cleanup-work` 는 컨테이너를 건드리지 않으므로 다음 release 반입까지 살았다.
# 등록부 + EXIT trap 으로 닫는다 — `_die` 의 `exit` 도, errexit 도, 신호도 같은 자리를 지난다.
TRANSFER_HOST_FILES=()
TRANSFER_IN_CONTAINER=()

_transfer_cleanup() {
  local f entry
  for f in ${TRANSFER_HOST_FILES[@]+"${TRANSFER_HOST_FILES[@]}"}; do rm -f "$f" 2>/dev/null || true; done
  for entry in ${TRANSFER_IN_CONTAINER[@]+"${TRANSFER_IN_CONTAINER[@]}"}; do
    docker exec "${entry%%:*}" rm -f "${entry#*:}" >/dev/null 2>&1 || true
  done
  TRANSFER_HOST_FILES=()
  TRANSFER_IN_CONTAINER=()
}
# 한 자리에서 둘을 한다 — 덤프 정리와 「원문은 이미 들어갔다」 경고. `_die`·errexit·신호가 모두 여기를
# 지난다(신호 trap 도 이 함수를 부른 뒤 자기 신호로 죽는다).
_on_exit() {
  local rc=$?
  _transfer_cleanup
  [ "$rc" -ne 0 ] && _import_warn
  return "$rc"
}
trap _on_exit EXIT

# 한 표를 옮긴다 — **전송 수단은 이 함수 하나**다. 예행(전수 사본 → 부분집합)과 운영 반입(부분집합 →
# 운영)이 **같은 함수**를 쓴다: 예행이 잰 것과 운영이 하는 것이 같아야 한다.
#
# **싱크를 식별자 하나로 받는다**(cr N-8) — psql 함수와 컨테이너 이름이 독립 인자였던 동안 그 쌍이
# 구조로 묶여 있지 않았다. 지금은 `subset`|`prod` 에서 둘을 안에서 유도한다.
#
# **파이프로 직접 흘리지 않는다**(vr H-2, 실측으로 확인했다). 원천 psql 이 스트리밍 **도중** 실패하면
# 그 출력은 **행 경계에서** 끊기고(트레일러 없음), 싱크의 binary `COPY FROM STDIN` 은 그 EOF 를
# **정상 종료로 받아 부분을 커밋한다**: 10,000 행 가운데 4,999 행이 커밋됐고 `pipefail` 이 rc 1 을
# 주었지만 **행은 이미 들어가 있었다**. `raw_observation` 은 append-only 라 그 행을 지울 수도 없다.
# (바이트 중간에서 끊긴 스트림은 서버가 `unexpected EOF` 로 거부한다 — 그 경우만 안전했던 것이고,
# 행 경계에서 끊기는 것이 바로 원천 실패의 모양이다.)
#
# 그래서 세 겹을 둔다.
#   ① **덤프를 파일로 받는다** — 평범한 명령이라 종료 코드가 신뢰된다(파이프가 아니다).
#   ② **트레일러를 본다** — binary COPY 의 끝 두 바이트는 `ffff` 다. 없으면 끊긴 덤프다.
#   ③ **한 트랜잭션 안에서 계수를 대조한 뒤 커밋한다** — staging 표에 적재하고 원천에서 미리 센 수와
#      같을 때만 본 표로 `INSERT`. 다르면 `RAISE` 로 트랜잭션 전체가 롤백된다.
# 음성 대조 둘을 버릴 postgres 에서 쟀다: 바이트 절단 → `unexpected EOF` · 커밋 0 / 행 경계 절단
# (트레일러 없음, 바이트 온전 — H-2 의 그 모양) → 계수 대조가 `4999 <> 10000` 으로 거부 · 커밋 0.
#
# staging 은 `CREATE TEMP TABLE … (LIKE <표>)` 라 **열 목록을 손으로 적지 않는다**(vr L-3) — 판이
# 어긋나면 `INSERT … SELECT` 가 그 자리에서 실패한다.
_copy_table() {
  local source_id="$1" query="$2" expected="$3" table="$4" sink_id="$5" label="$6"
  local source sink sink_container
  source="$(_psql_for "$source_id")"
  sink="$(_psql_for "$sink_id")"
  sink_container="$(_container_for "$sink_id")"
  local dump="${WORK}/transfer-${label}.bin" script="${WORK}/transfer-${label}.sql"
  local in_container_dump="/tmp/m16-16a0-${label}.bin" in_container_script="/tmp/m16-16a0-${label}.sql"
  TRANSFER_HOST_FILES+=("$dump" "$script")

  # ① 덤프 — 리다이렉션이라 종료 코드가 이 명령 자신의 것이다.
  "$source" -At -c "COPY (${query}) TO STDOUT (FORMAT binary)" >"$dump" \
    || _die "[${label}] 원천 덤프가 실패했다 — 싱크에는 아무것도 보내지 않았다" 4

  # ② 트레일러.
  local trailer
  trailer="$(tail -c 2 "$dump" | xxd -p)"
  [ "$trailer" = "ffff" ] \
    || _die "[${label}] 덤프가 binary COPY 트레일러로 끝나지 않는다(끝 2바이트 ${trailer}) — 끊긴 덤프다. 싱크에는 아무것도 보내지 않았다" 4

  # ③ 한 트랜잭션: staging 적재 → 계수 대조 → 본 표 INSERT.
  cat >"$script" <<SQL
CREATE TEMP TABLE m16_stage (LIKE ${table});
\\copy m16_stage from '${in_container_dump}' (format binary)
DO \$m16\$
BEGIN
  IF (SELECT count(*) FROM m16_stage) <> ${expected} THEN
    RAISE EXCEPTION '적재 행 수가 원천 계수와 다르다: % <> ${expected}', (SELECT count(*) FROM m16_stage);
  END IF;
END
\$m16\$;
INSERT INTO ${table} SELECT * FROM m16_stage;
SQL
  # 등록부에 **먼저** 올린다 — `docker cp` 가 중간에 죽어도 그 자리가 정리 대상이다.
  TRANSFER_IN_CONTAINER+=("${sink_container}:${in_container_dump}" "${sink_container}:${in_container_script}")
  docker cp "$dump" "${sink_container}:${in_container_dump}" >/dev/null \
    || _die "[${label}] 덤프를 싱크 컨테이너로 넣지 못했다" 4
  docker cp "$script" "${sink_container}:${in_container_script}" >/dev/null \
    || _die "[${label}] 적재 스크립트를 싱크 컨테이너로 넣지 못했다" 4
  local rc=0
  "$sink" -1 -q -f "$in_container_script" || rc=$?
  _transfer_cleanup
  [ "$rc" -eq 0 ] \
    || _die "[${label}] 적재가 실패했다(rc ${rc}) — 한 트랜잭션이라 그 표에는 아무것도 커밋되지 않았다" 4
  echo "transfer[${label}]: ${expected} 행 — 트레일러 확인 · 계수 대조 뒤 커밋"
}

# 식별자 → psql 함수 이름 / 컨테이너 이름. 쌍을 한 자리에서 유도한다(cr N-8).
_psql_for() {
  case "$1" in
    full) echo _psql_full ;;
    subset) echo _psql_subset ;;
    prod) echo _psql_prod ;;
    *) _die "모르는 DB 식별자: $1" 2 ;;
  esac
}

_container_for() {
  case "$1" in
    full) echo "$PG_FULL" ;;
    subset) echo "$PG_SUBSET" ;;
    prod) echo "$PROD_PG" ;;
    *) _die "모르는 DB 식별자: $1" 2 ;;
  esac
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
  local sink
  sink="$(_psql_for "$1")"
  "$sink" -At <<SQL
SELECT 'opening_result ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((${_CANONICAL_ROW_JSON})::text) AS h FROM opening_result o) s
UNION ALL
SELECT 'opening_reserve_price ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5((to_jsonb(o) - 'created_at' - 'updated_at')::text) AS h FROM opening_reserve_price o) s;
SQL
}

# 음성 대조 — **표마다** 첫 행의 한 칸을 **바꿔치운** 읽기 투영의 해시다. 표를 바꾸지 않는다(가드
# 트리거와 싸우지 않는다). 이 값이 baseline 과 같으면 위 등식은 아무것도 재지 않는다.
#
# **두 표를 다 덮는다**(cr M-2 의 유효한 나머지) — 앞 판은 `opening_result` 만 재고 등식 2a 의 더 큰
# 쪽인 `opening_reserve_price`(188,775 행)에는 대조가 아예 없었다.
#
# **더하기가 아니라 바꿔치우기다.** `jsonb_set` 으로 **실재하는 열의 값**을 바꾼다 — 없는 키를 더하는
# 변이는 「키를 더하면 달라진다」만 보이고 등식이 존재하는 사유(「값이 달라지면 달라진다」)를 재지
# 않는다. 고른 칸은 둘 다 `revision`(두 표에 실재하고 전 행이 1 이다 — NULL 분기가 없다).
# (cr M-2 는 `participant_count` 가 `opening_result` 에 **없다**고 적었는데 그것은 거짓이다 — V4 가
# 더했고 24,000 행 전부 채워져 있다. 그래도 `revision` 이 두 표에 공통이라 그쪽을 쓴다.)
_canonical_digest_mutated() {
  local sink
  sink="$(_psql_for "$1")"
  "$sink" -At <<SQL
WITH base AS (SELECT notice_number, notice_round, ${_CANONICAL_ROW_JSON} AS j FROM opening_result o),
     mutated AS (
       SELECT md5((CASE WHEN row_number() OVER (ORDER BY notice_number, notice_round) = 1
                        THEN jsonb_set(j, '{revision}', to_jsonb((j->>'revision')::bigint + 1))
                        ELSE j END)::text) AS h
         FROM base)
SELECT 'opening_result ' || count(*) || ' ' || md5(string_agg(h, E'\n' ORDER BY h)) FROM mutated
UNION ALL
SELECT 'opening_reserve_price ' || count(*) || ' ' || md5(string_agg(h, E'\n' ORDER BY h)) FROM (
  SELECT md5((CASE WHEN row_number() OVER (ORDER BY notice_number, notice_round, reserve_price_sequence) = 1
                   THEN jsonb_set(j, '{revision}', to_jsonb((j->>'revision')::bigint + 1))
                   ELSE j END)::text) AS h
    FROM (SELECT notice_number, notice_round, reserve_price_sequence,
                 to_jsonb(o) - 'created_at' - 'updated_at' AS j
            FROM opening_reserve_price o) b) s2;
SQL
}

# **등식이 깨지면 비-0 으로 돌아오고 표식을 지운다**(cr M-1). 앞 판은 stderr 에 한 줄 찍고 0 으로
# 끝났고, `prod-import` 는 `compare` 가 돌았는지도 무엇을 말했는지도 보지 않았다 — runbook 이 유일한
# 하드 스톱으로 세운 「등식 2 가 깨지면 멈춘다」가 **사람이 읽어야만** 섰다.
step_compare() {
  _running_container "$PG_FULL" || _die "전수 사본이 돌고 있지 않다" 3
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다" 3
  rm -f "$COMPARE_OK"
  local failures=0
  echo "== 등식 1 — 예행 승격의 산출 =="
  _psql_full -c "select 'full' side, 'opening_result' t, count(*) from opening_result union all select 'full','opening_reserve_price',count(*) from opening_reserve_price"
  _psql_subset -c "select 'subset' side, 'opening_result' t, count(*) from opening_result union all select 'subset','opening_reserve_price',count(*) from opening_reserve_price"
  echo "== 등식 2a — canonical 행 집합(키 + 내용 해시) =="
  local a b
  a="$(_canonical_digest full)"
  b="$(_canonical_digest subset)"
  printf 'full:\n%s\nsubset:\n%s\n' "$a" "$b"
  if [ "$a" = "$b" ]; then
    echo "등식 2a: 같다"
  else
    echo "등식 2a: **다르다** — 부분집합 규칙을 넓힌다(보고서에 사유를 적는다)" >&2
    failures=$(( failures + 1 ))
  fi
  echo "-- 음성 대조(표마다 한 행의 개정 번호를 바꿔치운 투영) --"
  local m
  m="$(_canonical_digest_mutated subset)"
  printf 'mutated:\n%s\n' "$m"
  # **표마다 집행한다**(vr R2-L3). 묶음을 통째로 비교하면 한 표의 변이가 공허해도 다른 표가 달라져
  # 통과한다 — 「두 표 모두」가 이 대조의 주장이므로 줄 단위로 본다.
  local t bline mline
  for t in opening_result opening_reserve_price; do
    bline="$(printf '%s\n' "$b" | command grep "^${t} " || true)"
    mline="$(printf '%s\n' "$m" | command grep "^${t} " || true)"
    if [ -n "$bline" ] && [ -n "$mline" ] && [ "$bline" != "$mline" ]; then
      echo "음성 대조(${t}): 해시가 달라진다"
    else
      echo "음성 대조(${t}): **같거나 읽지 못했다** — 그 표의 등식 2a 가 아무것도 재지 않는다(술어를 고친다)" >&2
      failures=$(( failures + 1 ))
    fi
  done
  echo "== 등식 2b — 스냅숏 산출 checksum =="
  local f fa fb
  for f in rows.jsonl sample-list.tsv; do
    fa="$(sha256sum "${OUT_FULL}/${f}" 2>/dev/null | cut -d' ' -f1 || true)"
    fb="$(sha256sum "${OUT_SUBSET}/${f}" 2>/dev/null | cut -d' ' -f1 || true)"
    printf '%-16s full=%s subset=%s\n' "$f" "${fa:0:16}" "${fb:0:16}"
    if [ -z "$fa" ] || [ "$fa" != "$fb" ]; then
      echo "등식 2b(${f}): **다르다 또는 없다**" >&2
      failures=$(( failures + 1 ))
    fi
  done
  # manifest 는 snapshot_id 를 싣고 그 값이 label 마다 다르므로 **그 칸을 뺀 나머지**를 비교한다.
  fa="$(_manifest_digest "${OUT_FULL}/manifest.json")"
  fb="$(_manifest_digest "${OUT_SUBSET}/manifest.json")"
  printf '%-16s full=%s subset=%s (snapshot id 칸 제외)\n' manifest.json "${fa:0:16}" "${fb:0:16}"
  if [ -z "$fa" ] || [ "$fa" != "$fb" ]; then
    echo "등식 2b(manifest.json): **다르다 또는 없다**" >&2
    failures=$(( failures + 1 ))
  fi
  echo "== 정의상 달라지는 칸 =="
  echo "promote groupsRead·outsideSample·maskedRows·expiredRows / snapshot outsideSample — 표 전체를 세는 칸이다(부분집합에는 표본 밖 행이 없다)"
  if [ "$failures" -eq 0 ]; then
    printf 'compare ok %s\n' "$(date -Is)" >"$COMPARE_OK"
    echo "compare: 등식 1·2 와 음성 대조가 모두 섰다 — ${COMPARE_OK} 를 썼다(prod-import 가 이것을 요구한다)"
  else
    echo "compare: **${failures} 건이 서지 않았다** — ${COMPARE_OK} 를 쓰지 않았다(prod-import 가 거부한다)" >&2
    exit 4
  fi
}

_manifest_digest() {
  [ -f "$1" ] || return 0
  python3 -I -c 'import json,sys,hashlib
d=json.load(open(sys.argv[1])); d.pop("snapshot_id",None)
print(hashlib.sha256(json.dumps(d,sort_keys=True,ensure_ascii=False).encode()).hexdigest())' "$1"
}

# --- 단계: 운영 -------------------------------------------------------------
#
# **운영 쓰기 단계는 전부 `tools/prod-env.sh` 를 지난다**(계약 갱신 ① · cr H-2·H-3 = vr H-3).
# `docker/compose.prod.yaml` 머리말이 그 규율을 명시한다 — 「직접 부르지 않는다 — 호출의 단일 출처는
# `tools/prod-env.sh` 의 `BIDVECTOR_PROD_COMPOSE` 이고, 반입·되돌림·헬스 스크립트가 모두 그것을
# 지난다」. 앞 판은 compose 호출을 손으로 짜고 그 일곱(JVM 옵션 검사 · 잠금 둘 · 설정 표면 · 잔존 ·
# 신호 trap) **가운데 하나도** 하지 않았다.
#
# 가장 아픈 것이 **잠금**이었다. `systemctl is-active` 는 한 순간의 사진이고, 네 unit 은 전부
# `Type=oneshot RemainAfterExit=no` 라 **도는 동안 `activating`** 이다(실측) — `= active` 와만 비교한
# 술어는 정확히 막아야 할 순간에 통과했다. 지금은 ⓐ `inactive`·`failed` 만 통과시키고(그 밖 전부 거부)
# ⓑ **잠금이 정본**이다: `_prod_project_lock` 을 쥐면 수집·평가 타이머가 발화해도 그쪽이 경합으로
# 미룬다(그 래퍼들이 같은 잠금을 같은 순서로 잡는다).
#
# **반입과 승격 사이에 잠금을 놓는다 — 그리고 그 틈을 가드로 닫는다.** 둘을 한 단계로 묶지 않은 사유
# 셋: ① 이 slice 의 주된 안전 성질은 「한 번에 한 단계 · 사람이 결과를 읽는다」이고, 가장 위험한 두
# 쓰기를 한 단계로 묶으면 그 성질이 사라진다 ② 두 단계에 걸쳐 flock 을 쥐려면 배경 보유 프로세스가
# 필요하고, 그것은 주인 없는 고아 잠금이라는 새 실패 모양을 만든다 ③ 틈은 **막는 것보다 재는 것**이
# 쉽다 — `prod-promote` 가 「반입 집합의 키가 운영에 전부 있는가」를 세므로, 그 사이에 무엇이
# 끼어들었어도 반입이 온전한지는 판정된다. 그 계수는 **반입 키의 존재**를 세고 표 전체 행 수를 세지
# 않으므로, 틈 사이에 수집이 돌아 행이 늘어도 거짓 거부가 나지 않는다.

PROD_PG="bidvector-v2-prod-postgres-1"
PROD_DIR="/srv/bidvector-v2"
PROD_ENV="/etc/bidvector-v2/prod.env"
PROD_STATE_DIR="/var/lib/bidvector-v2"
PROD_STATE="${PROD_STATE_DIR}/current"
BACKUP_DIR="${WORK}/prod-backup"
BEFORE_FILE="${WORK}/prod-before.txt"
# 반입 전 **원래 공고**의 키별 해시 — 4b 를 행 단위로 판정하는 자리다.
BEFORE_NOTICE_FILE="${WORK}/prod-before-notice.tsv"
# **반입이 시작됐다는 영속 표식**(vr R3-H1 = cr R3-4). 앞 판은 그 사실을 **부분집합 사본이 떠 있는가**
# 로 알아봤고, 사본은 재부팅·docker 재시작·`cleanup` 으로 사라진다 — 그러면 백업 신선도 검사로 떨어져
# 반입이 끝난 상태에서 **「백업을 치우고 다시」**가 다시 났다(실측). 표식은 `$WORK` 에 남으므로 사본의
# 생존과 무관하다. 첫 `_copy_table`(= 원문 커밋) **앞에** 쓴다.
IMPORT_STARTED_MARK="${WORK}/prod-import-started"

# 경합(미룸)은 4, 전제 실패는 3 — 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다(형제 래퍼 선례).
_prod_lock_rc() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }

# **잠금 둘을 먼저 쥔다**(vr R2-L1 — 형제 래퍼와 같은 순서). 앞 판은 release 태그·이미지·트리 커밋을
# **잠금 전에** 읽어, 그 사이에 `prod-deploy.sh`(같은 프로젝트 잠금)가 끝나면 **낡은 태그로** 일회
# 컨테이너가 뜰 수 있었다. 기다리지 않으므로 교착이 없다.
#
# **한 프로세스에서 한 번만 쥔다.** `flock` 은 **열린 파일 기술**에 붙으므로 같은 파일을 다시 열어
# 잠그면 **같은 프로세스에서도 거부된다**(실측: 둘째 `flock -n` 이 경합 코드로 떨어진다). 그래서
# `prod-run` 이 세 단계를 차례로 돌 때 둘째 단계의 preflight 가 **거짓 경합**으로 죽는다 — 그 자리를
# 이 표식이 막는다. 잠금은 프로세스가 죽으면 커널이 놓으므로 고아 잠금이 남지 않는다.
PROD_LOCKS_HELD=0
_prod_acquire_locks() {
  [ "$PROD_LOCKS_HELD" -eq 1 ] && return 0
  _prod_project_lock "$BIDVECTOR_PROD_PROJECT" || _die "$_PROD_LOCK_ERR" "$(_prod_lock_rc)"
  mkdir -p "$WORK"
  _prod_lock "${WORK}/.import.lock" "6G 표본 반입" || _die "$_PROD_LOCK_ERR" "$(_prod_lock_rc)"
  PROD_LOCKS_HELD=1
}

# 운영 쓰기 단계의 공통 preflight — 기존 래퍼와 **같은 순서**다(prod-evaluation-commit.sh 선례).
# `BIDVECTOR_PROD_COMPOSE` 를 세우고 프로젝트 이름·잠금·설정 표면·잔존까지 본 뒤 돌아온다.
# 성공하면 `PROD_COMPOSE` 배열과 `PROD_PROJ` 가 선다.
_prod_preflight() {
  local what="$1"
  # shellcheck source=tools/prod-env.sh
  . "${REPO_ROOT}/tools/prod-env.sh"
  # **이 스크립트는 반입 트리의 사본으로 돌아야 한다.** `prod-env.sh` 의 compose 파일 목록은
  # **상대 경로**이고 그 뿌리는 자기 위치에서 나온다 — 개발 트리에서 부르면 **개발 트리의 compose
  # 파일**로 운영 스택을 조립한다. 형제 래퍼들이 모두 반입 트리의 사본으로 돌기 때문에 그 함정이
  # 지금까지 없었다.
  [ "${BIDVECTOR_PROD_REPO_ROOT:-}" = "$PROD_DIR" ] \
    || _die "운영 단계는 반입 트리의 사본으로 돌려야 한다 — 지금 뿌리는 '${BIDVECTOR_PROD_REPO_ROOT:-?}' 이고 반입 트리는 '${PROD_DIR}' 다. 이 slice 가 머지·반입된 뒤 '${PROD_DIR}/tools/sample-import-6g.sh ${what}…' 로 돌린다(예행 단계는 어느 트리에서나 돈다)" 3
  # compose 판 — 형제 래퍼가 부르는 술어다(vr R2-L1).
  _prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3

  # 금지 JVM 옵션 — 술어는 기존 래퍼와 **같은 것**이다.
  _prod_jvm_env_log_free || _die "${_PROD_HTTPCLIENT_LOG_ERR}" 3

  _prod_acquire_locks

  # 잠금을 쥔 **뒤에** 반입 기록을 읽는다 — 이 시점의 태그가 이 run 이 쓸 태그다.
  [ -r "$PROD_STATE" ] || _die "운영 release 상태 파일을 읽을 수 없다: ${PROD_STATE}" 3
  PROD_REL="$(cat "$PROD_STATE")"
  _prod_valid_tag "$PROD_REL" || _die "반입 기록이 release 태그 모양이 아니다(${PROD_STATE})" 3
  local man="${PROD_STATE_DIR}/releases/${PROD_REL}.manifest"
  [ -r "$man" ] || _die "release manifest 가 없다: ${PROD_REL}(${man})" 3
  _prod_images_match "$man" "$PROD_REL" || _die "${_PROD_IMAGE_ERR} — ${what}하지 않는다" 3
  _prod_git_sha_match "$man" || _die "${_PROD_GIT_SHA_ERR} — ${what}하지 않는다" 3

  PROD_COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$PROD_ENV")
  export BIDVECTOR_RELEASE_TAG="$PROD_REL"
  local cfg
  cfg="$("${PROD_COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
  _prod_config_surface_ok "$cfg" || _die "${_PROD_SURFACE_ERR} — ${what}하지 않는다" 3
  # **검사한 것 == 도는 것**(cr N-6). 승격은 `BIDVECTOR_APP_MEM_LIMIT` 를 더해 돌므로, 그 env 를
  # 함께 준 해석에서도 **설정 표면이 같은지** 본다. 그 변수는 `mem_limit` 만 건드리고 app 의 env 키
  # 집합에는 닿지 않는다는 것이 이 단언의 내용이고, 닿는 날 그 자리에서 멈춘다.
  local cfg_run
  cfg_run="$(BIDVECTOR_APP_MEM_LIMIT="$PROMOTE_MEM" "${PROD_COMPOSE[@]}" config --format json 2>/dev/null)" \
    || _die "한도를 덮은 운영 compose 를 해석하지 못했다" 3
  _prod_config_surface_ok "$cfg_run" || _die "${_PROD_SURFACE_ERR}(한도를 덮은 해석) — ${what}하지 않는다" 3
  _prod_same_app_env "$cfg" "$cfg_run" \
    || _die "한도를 덮으면 app 의 env 키 집합이 달라진다 — 검사한 설정과 도는 설정이 갈린다. ${what}하지 않는다" 3

  PROD_PROJ="$(printf '%s' "$cfg" | jq -r .name)"
  [ -n "$PROD_PROJ" ] && [ "$PROD_PROJ" != null ] || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
  [ "$PROD_PROJ" = "$BIDVECTOR_PROD_PROJECT" ] \
    || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROD_PROJ} ≠ ${BIDVECTOR_PROD_PROJECT}" 3
  _prod_oneoff_residue "$PROD_PROJ" || _die "${_PROD_ONEOFF_ERR}" 3

  # 접속 이름 둘 — 해석된 compose 에서 읽고 **값은 찍지 않는다**. env 파일을 직접 읽지 않는다.
  PROD_USER="$(printf '%s' "$cfg" | jq -r '.services.postgres.environment.POSTGRES_USER')"
  PROD_DB="$(printf '%s' "$cfg" | jq -r '.services.postgres.environment.POSTGRES_DB')"
  { [ -n "${PROD_USER:-}" ] && [ "$PROD_USER" != null ] && [ -n "${PROD_DB:-}" ] && [ "$PROD_DB" != null ]; } \
    || _die "운영 접속 이름을 읽지 못했다" 3

  _prod_timers_idle
  _running_container "$PROD_PG" || _die "운영 postgres 가 돌고 있지 않다" 3
}

# app 서비스의 env **키와 값**이 두 해석에서 같은가 — 한도를 덮는 것이 설정 표면을 건드리지 않음을
# 단언한다(cr N-6). `mem_limit` 은 env 가 아니므로 이 비교에 들어오지 않는다.
_prod_same_app_env() {
  local a b
  a="$(printf '%s' "$1" | jq -S -c '.services.app.environment')"
  b="$(printf '%s' "$2" | jq -S -c '.services.app.environment')"
  [ "$a" = "$b" ]
}

_psql_prod() {
  [ -n "${PROD_USER:-}" ] && [ -n "${PROD_DB:-}" ] || _die "운영 접속 이름이 서지 않았다 — preflight 가 먼저다" 3
  docker exec -i "$PROD_PG" psql -v ON_ERROR_STOP=1 -U "$PROD_USER" -d "$PROD_DB" "$@"
}

# **`inactive`·`failed` 만 통과시킨다**(vr H-3). 네 unit 은 `Type=oneshot` 이라 도는 동안
# `activating` 이고, 앞 판의 `= active` 비교는 그 상태를 보지 못했다. 허용을 열거하면 systemd 가
# 어떤 이름을 쓰든 「돌고 있다」가 거부로 떨어진다. **다만 정본은 잠금이다** — 이 사진은 사람이 읽는
# 진단이고, 창 안에서 타이머가 발화하는 것을 막는 것은 `_prod_project_lock` 이다.
#
# **잠금을 쥔 뒤에는 경고다 — 정지가 아니다**(cr R3-1 ⓒ = vr R3-L1). 이 사진이 보는 `activating` 유닛은
# 우리가 쥔 프로젝트 잠금 때문에 **아무것도 못 하고 경합 4 로 미뤄질** 유닛이다(그 래퍼가 같은 잠금을
# 같은 순서로 잡는다). 그런데 앞 판은 그 「진단」이 hard `_die` 라서, 반입을 커밋한 뒤 승격 앞에서
# `prod-run` 을 끊고 운영자를 재개 경로로 밀어냈다 — `prod-run` 이 없애려던 틈을 스스로 만드는 길이다.
# 겹침을 실제로 막는 것은 잠금이고, 그 획득이 이 사진보다 앞선다.
_prod_timers_idle() {
  local u state bad=""
  for u in bidvector-collection bidvector-evaluation-commit bidvector-notification-sweep bidvector-notification-relay; do
    state="$(systemctl is-active "${u}.service" 2>/dev/null || true)"
    case "$state" in
      inactive | failed) ;;
      *) bad="${bad} ${u}=${state:-읽지못했다}" ;;
    esac
  done
  [ -z "$bad" ] && return 0
  if [ "${PROD_LOCKS_HELD:-0}" -eq 1 ]; then
    echo "sample-import-6g: **경고** — 멈춘 상태가 아닌 운영 unit 이 있다(${bad# }). 잠금을 이미 쥐었으므로 그 래퍼는 경합(4)으로 미뤄진다 — 진행한다" >&2
    return 0
  fi
  _die "운영 unit 이 멈춘 상태가 아니다(${bad# }) — 끝난 뒤에 다시" 3
}

# 신호 trap — 일회 컨테이너를 치우고 **운영 쓰기가 있었을 수 있다**고 말한다(cr H-3).
_prod_on_signal() {
  local sig="$1"
  trap - TERM INT HUP
  [ -n "${PROD_ONEOFF:-}" ] && docker rm -f "$PROD_ONEOFF" >/dev/null 2>&1 || true
  # **마스킹 전 덤프를 신호 경로에서도 지운다**(cr N-2) — host 와 싱크 컨테이너 둘 다.
  _transfer_cleanup
  echo "sample-import-6g: ${sig} 로 끝났다 — 일회 컨테이너 ${PROD_ONEOFF:-없음} 와 전송 덤프를 치웠다. **운영 DB 쓰기가 일어났을 수 있다**: prod-verify 로 상태를 재고, 반쪽이면 rollback.md 의 백업 복원으로 간다" >&2
  _import_warn
  kill -s "$sig" $$
}
_prod_trap_install() {
  trap '_prod_on_signal TERM' TERM
  trap '_prod_on_signal INT' INT
  trap '_prod_on_signal HUP' HUP
}

step_prod_backup() {
  _prod_preflight "백업"
  mkdir -p "$(dirname "$BACKUP_DIR")"
  if [ -f "${BACKUP_DIR}/manifest.json" ]; then
    # **반입이 시작된 뒤에는 신선도를 묻지 않는다**(vr R2-H1 · R3-H1). 그 백업은 반입 전 상태를 담은
    # **되돌림 원천**이고, 「낡았다」로 읽어 지우라고 말하면 그 원천이 사라진다.
    #
    # 판정은 **셋을 차례로** 본다 — 사본의 생존에 기대지 않는다(R3-H1 의 우회가 그것이었다).
    # ① 영속 표식이 있으면 반입이 시작됐다 ② 사본이 떠 있으면 실제 계수로 본다 ③ 사본이 없어 **셀 수
    # 없으면** 신선도로 가지 않는다 — 셀 수 없는 것과 「반입 0」은 다르고, 뒤의 처방(백업을 지운다)은
    # 돌이킬 수 없다.
    if [ -f "$IMPORT_STARTED_MARK" ]; then
      echo "prod-backup: 백업이 있고 **반입이 시작된 표식**이 있다(${IMPORT_STARTED_MARK}) — 이 백업이 반입 전 상태를 담은 유일한 되돌림 원천이다. **지우지 않는다.** 아무것도 하지 않았다. 표식만 남고 **반입 키가 0** 인 경우(전송이 커밋 0 으로 실패했거나 쓰기 전에 죽었다)에는 status 로 그 0 을 확인한 뒤 표식 파일을 지우고 다시 돌린다 — runbook 「표식만 남았을 때」"
      return 0
    fi
    if _running_container "$PG_SUBSET"; then
      _prod_import_counts
      if [ "${IMP_HAVE_OBS:-0}" != "0" ] || [ "${IMP_HAVE_NOTICE:-0}" != "0" ]; then
        echo "prod-backup: 백업이 있고 **반입이 이미 시작됐다**(원문 ${IMP_HAVE_OBS}/${IMP_WANT_OBS} · 공고 ${IMP_HAVE_NOTICE}/${IMP_WANT_NOTICE}) — 이 백업이 반입 전 상태를 담은 유일한 되돌림 원천이다. **지우지 않는다.** 아무것도 하지 않았다"
        return 0
      fi
      _prod_backup_fresh_or_die
      echo "prod-backup: 백업이 이미 있고 신선하다(${BACKUP_DIR}) — 아무것도 하지 않았다"
      return 0
    fi
    _die "백업이 있는데 **반입 상태를 셀 수 없다** — 부분집합 사본이 돌고 있지 않아 반입 키를 대조할 수 없다(${PG_SUBSET}). 이 백업이 반입 전 상태를 담은 되돌림 원천일 수 있으므로 **지우지 않는다**. 사본을 띄운 뒤(subset-up) 다시 돌려 상태를 보거나, 반입이 끝났다면 prod-verify 로 잰다" 3
  fi
  # **비었지 않은데 manifest 가 없다** = 반쯤 실패한 백업이다(cr L-4). `db-backup.sh` 는 비어 있지
  # 않은 출력 디렉터리를 거절하므로, 그 사실을 말하지 않으면 모든 재시도가 영구히 죽는다.
  if [ -d "$BACKUP_DIR" ] && [ -n "$(ls -A "$BACKUP_DIR" 2>/dev/null || true)" ]; then
    _die "백업 디렉터리가 비었지 않은데 manifest 가 없다(${BACKUP_DIR}) — 반쯤 실패한 백업이다. 그 안을 보고 지운 뒤 다시(db-backup.sh 는 비어 있지 않은 자리를 거절한다)" 3
  fi
  _confirm "운영 DB 를 백업한다(tools/db-backup.sh · 산출 ${BACKUP_DIR})"
  "${REPO_ROOT}/tools/db-backup.sh" "$PROD_PG" "$BACKUP_DIR" \
    || _die "백업이 실패했다 — 반입을 시작하지 않는다" 4
  chmod 700 "$BACKUP_DIR"
  echo "prod-backup: 끝 — 이 백업이 반입의 되돌림 원천이다(rollback.md)"
}

# **백업의 신선도**(vr M-2). 앞 판은 manifest 의 **존재**만 봤다 — 반입이 한 번 거부된 뒤 다음날
# 재시도하면 그 사이의 수집분이 백업 밖이고, 복원은 그것을 잃는다. 술어는 manifest 가 적은 표별 행
# 수와 **지금 운영의 행 수**가 반입 대상 두 표에서 같은가다(수집이 돌았으면 늘어나 있다).
#
# **술어는 백업 자신의 측정을 되읽는다 — 둘째 구현을 두지 않는다.** manifest 의
# `measurements.tables.<표>` 는 행 수와 **내용 해시**를 함께 담으므로(`db-backup.sh` 의 `_tables_json`),
# 행 수만 보는 것보다 세다: 행 수가 같은 채 내용이 바뀐 경우도 잡는다. 반입 **전**에만 부르므로 그
# 해시는 운영 두 표의 작은 상태에서 계산된다.
_prod_backup_fresh_or_die() {
  local man="${BACKUP_DIR}/manifest.json" t want_rows want_sha have
  [ -r "$man" ] || _die "백업 manifest 를 읽을 수 없다: ${man}" 3
  # **마지막 겹**(vr R3-H1) — 이 함수의 처방은 「백업을 치우고 다시」이고 그것은 되돌릴 수 없다.
  # 반입이 시작됐다면 그 처방이 틀렸으므로, 호출자의 순서에 기대지 않고 여기서도 막는다.
  [ -f "$IMPORT_STARTED_MARK" ] \
    && _die "반입이 시작된 표식이 있다(${IMPORT_STARTED_MARK}) — 백업 신선도를 묻지 않는다. 이 백업은 반입 전 상태를 담은 되돌림 원천이다. **지우지 않는다**. 표식만 남고 **반입 키가 0** 이면(전송이 커밋 0 으로 실패했거나 쓰기 전에 죽었다) status 로 그 0 을 확인한 뒤 표식 파일을 지우고 다시 돌린다 — runbook 「표식만 남았을 때」" 3
  for t in raw_observation notice; do
    want_rows="$(python3 -I -c 'import json,sys
m=json.load(open(sys.argv[1]))["measurements"]["tables"].get(sys.argv[2])
print(m["rows"] if m else "?")' "$man" "$t" 2>/dev/null || echo '?')"
    want_sha="$(python3 -I -c 'import json,sys
m=json.load(open(sys.argv[1]))["measurements"]["tables"].get(sys.argv[2])
print(m["contentSha256"] if m else "?")' "$man" "$t" 2>/dev/null || echo '?')"
    [ "$want_rows" != "?" ] && [ "$want_sha" != "?" ] \
      || _die "백업 manifest 에서 ${t} 의 측정을 읽지 못했다 — 신선도를 판정할 수 없다" 3
    # 식은 `db-backup.sh` 의 것과 같다 — 같은 수를 두 방법으로 세지 않는다.
    have="$(_psql_prod -At -c "select count(*)::text || '|' || coalesce(encode(sha256(convert_to(string_agg(r::text, chr(10) order by r::text), 'UTF8')), 'hex'), 'empty') from public.${t} r")"
    [ "${want_rows}|${want_sha}" = "$have" ] \
      || _die "백업이 낡았다 — ${t} 가 백업 당시 ${want_rows} 행이고 지금과 행 수 또는 내용이 다르다. 그 차이는 복원이 잃는 행이다. 백업 디렉터리를 치우고 prod-backup 을 다시 돌린 뒤 반입한다" 3
  done
}

# 운영 반입 — **부분집합 DB 가 원천이다**(예행에서 등식 2 를 지난 그 바이트). 전수 사본을 다시 읽지
# 않는다: 운영에 들어가는 것은 예행이 잰 것과 같아야 한다.
#
# canonical 표(opening_result·opening_reserve_price)는 **옮기지 않는다** — 승격은 운영에서 돈다
# (D-16A0-1). provenance_authority 는 마이그레이션(V2)이 심으므로 옮기지 않는다.
step_prod_import() {
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다 — 반입 원천이 없다" 3
  # **등식 2 가 섰다는 표식을 요구한다**(cr M-1) — runbook 의 하드 스톱을 코드가 집행한다.
  [ -f "$COMPARE_OK" ] \
    || _die "등식 2 통과 표식이 없다(${COMPARE_OK}) — 'compare' 를 돌려 등식 1·2 와 음성 대조가 모두 서는 것을 확인한 뒤에 반입한다(D-16A0-2)" 3
  _prod_preflight "반입"
  [ -f "${BACKUP_DIR}/manifest.json" ] || _die "반입 직전 백업이 없다 — prod-backup 이 먼저다(D-16A0-4)" 3

  # **반입 상태를 신선도보다 먼저 센다**(vr R2-H1). 순서가 거꾸로였을 때, 반입이 한 표라도 커밋된
  # 뒤에는 운영 행 수가 백업 당시와 달라 **언제나** 「백업이 낡았다 … 치우고 다시」가 났다 — 원문 표는
  # append-only 라 백업 복원이 유일한 되돌림인 바로 그 순간에 스크립트가 **그 백업을 지우라고**
  # 지시했다. 반입 키가 운영에 있으면 신선도를 묻지 않는다: 그 백업은 **반입 전 상태**를 담은 것이고
  # 「낡음」이 아니라 **원천**이다.
  _prod_import_counts
  local w_obs="$IMP_WANT_OBS" w_notice="$IMP_WANT_NOTICE"
  local h_obs="$IMP_HAVE_OBS" h_notice="$IMP_HAVE_NOTICE"
  if [ "$h_obs" = "$w_obs" ] && [ "$h_notice" = "$w_notice" ]; then
    echo "prod-import: 반입 집합이 이미 운영에 전부 있다(원문 ${h_obs} · 공고 ${h_notice}) — 아무것도 하지 않았다. 다음은 prod-promote"
    return 0
  fi
  if [ "${h_obs:-0}" != "0" ] || [ "${h_notice:-0}" != "0" ]; then
    _die "반입이 반쯤 들어가 있다(원문 ${h_obs}/${w_obs} · 공고 ${h_notice}/${w_notice}) — 원문 표는 append-only 라 지울 수 없다. **백업을 지우지 말 것**: 그 백업이 유일한 되돌림 원천이다(rollback.md §2 의 복원으로 간다)" 3
  fi

  # 여기부터는 운영에 반입 키가 **하나도 없다** — 그래서 신선도 실패의 처방(백업을 다시 뜬다)이 맞다.
  _prod_backup_fresh_or_die
  [ "$(_psql_prod -At -c 'select coalesce(max(version::numeric)::text,$$none$$) from flyway_schema_history where version is not null')" = "30" ] \
    || _die "운영 판이 30 이 아니다 — 반입을 시작하지 않는다" 3
  # **`inserted_at` 보존의 전제를 스스로 단언한다**(vr M-4 · 팀장 지시). 접속 role 이 표 소유자의
  # 권한을 쓸 수 없으면 append-only 트리거가 적재 시각을 `now()` 로 덮고 D-16A0-3 이 조용히 깨진다.
  [ "$(_psql_prod -At -c "select pg_has_role(current_user, (select relowner from pg_class where oid='raw_observation'::regclass), 'USAGE')")" = "t" ] \
    || _die "운영 접속 role 이 raw_observation 의 소유자 권한을 갖지 않는다 — 그러면 append-only 트리거가 inserted_at 을 now() 로 덮어 D-16A0-3 이 깨진다. 반입하지 않는다" 3

  # **반입 집합에 열린 공고가 있는가**(vr H-1 · 계약 갱신 ①). 표본 24,000 의 마감은 전부 과거지만
  # 반입 집합에는 「같은 번호 다른 차수」로 들어온 **열린 공고가 있다**(실측 1 건). 넣는 것이 계약의
  # 결정이고, 그 수와 키를 **반입 전에 원천에서** 세어 적는다 — 등식 4a 가 그 수를 쓴다.
  _host_ready
  # **기준 시각을 먼저 정하고 그 시각으로 센다**(cr N-7). 앞 판은 `open_cnt` 를 부분집합의 `now()` 로,
  # `at` 을 운영의 `now()` 로 재서 **셋째 시각**이 생겼다 — 4a 의 등식은 양변이 같은 순간이어야 한다.
  local at open_cnt
  at="$(_psql_prod -At -c 'select now()')"
  open_cnt="$(_psql_subset -At -c "select count(*) from notice where deadline_at > '${at}'::timestamptz")"
  echo "prod-import: 반입 집합 안의 열린 공고 ${open_cnt} 건 — 반입 뒤 평가 후보가 그만큼 는다(계약 갱신 ①)"

  # 겹침 — **운영 질의가 실패하면 거부로 떨어진다**(vr M-1). `inherit_errexit` 가 명령 치환 안의
  # 실패를 전파하고, 계수가 숫자가 아니면 그 자리에서 죽는다.
  local dup_obs dup_notice
  dup_obs="$(_prod_overlap_obs)"
  dup_notice="$(_prod_overlap_notice)"
  case "$dup_obs" in '' | *[!0-9]*) _die "원문 키 겹침을 세지 못했다(값 '${dup_obs}') — 판정 불가, 반입하지 않는다" 3 ;; esac
  case "$dup_notice" in '' | *[!0-9]*) _die "공고 키 겹침을 세지 못했다(값 '${dup_notice}') — 판정 불가, 반입하지 않는다" 3 ;; esac
  [ "$dup_obs" = "0" ] || _die "원문 키가 운영과 ${dup_obs} 건 겹친다 — 반입하지 않는다" 3
  [ "$dup_notice" = "0" ] || _die "공고 키가 운영과 ${dup_notice} 건 겹친다 — 반입하지 않는다" 3

  # 등식 4 의 **반입 전 값**을 남긴다 — 위에서 정한 기준 시각 하나를 함께 적는다(vr H-4 · cr N-7).
  _prod_before_snapshot "$at" "$open_cnt" >"$BEFORE_FILE"
  echo "prod-import: 반입 전 값을 ${BEFORE_FILE} 에 적었다"
  _prod_trap_install
  _confirm "부분집합 DB 의 원문·공고를 운영 DB 로 옮긴다(운영 DB 쓰기다)"
  # **영속 표식을 첫 쓰기 앞에 남긴다**(vr R3-H1). 이 뒤의 어떤 경로에서도 백업 삭제를 권하지 않게
  # 하는 근거이고, 부분집합 사본의 생존과 무관하다.
  printf 'import started %s\n' "$(date -Is)" >"$IMPORT_STARTED_MARK"
  # FK 순서. 전송 수단은 예행과 **같은 함수**다(계수 대조 뒤에만 커밋한다).
  _copy_table subset "SELECT * FROM raw_observation" "$w_obs" raw_observation prod "prod-raw"
  # 원문이 들어간 뒤의 실패 문면은 **그 사실을 말해야 한다**(vr R2-H1) — 말하지 않으면 재실행을 부른다.
  IMPORT_RAW_DONE=1
  _copy_table subset "SELECT * FROM notice" "$w_notice" notice prod "prod-notice"
  echo "prod-import: 끝 — 다음은 prod-promote"
}

# 겹침은 **운영의 키를 부분집합 DB 로 가져와** 센다(그 반대가 아니다). 운영 쪽은 SELECT 뿐이고,
# 임시 표가 생기는 자리는 버릴 사본이다.
#
# psql 이 **stdin 에서 스크립트를 읽는** 꼴이라 COPY FROM STDIN 이 뒤따르는 줄을 먹는다 —
# 한 세션 안이어야 임시 표가 다음 문장까지 산다.
_prod_overlap_count() {
  local decl="$1" from="$2" select="$3" join="$4"
  {
    printf 'CREATE TEMP TABLE k(%s);\n' "$decl"
    printf 'COPY k FROM STDIN;\n'
    _psql_prod -At -c "SELECT ${select} FROM ${from}"
    printf '\\.\n'
    printf 'SELECT count(*) FROM %s;\n' "$join"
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

# 등식 4·3 의 양변이 읽는 **한 질의 묶음** — 두 자리에 적지 않는다.
#
# **기준 시각을 고정해 적는다**(vr H-4). 앞 판은 후보 수를 반입 전과 검증 때 각각 `now()` 로 재서,
# 그 사이에 마감이 지난 공고만큼 **거짓 불일치**가 났다. 지금은 이 함수가 기준 시각을 한 번 정해
# 줄로 적고 `prod-verify` 가 **그 시각으로** 다시 센다.
#
# `opening_result` 의 반입 전 수도 함께 적는다 — 등식 3 은 운영 전체가 아니라 **차분**으로 본다
# (반입 전에 canonical 행이 있으면 전체 비교는 거짓 불일치다).
_prod_before_snapshot() {
  local at="$1" open_cnt="$2"
  printf 'at %s\n' "$at"
  printf 'import_open %s\n' "$open_cnt"
  # **원래 공고의 키별 해시**를 따로 남긴다(vr R3-M1·M2 = cr R3-2·R3-3). 4b 공고를 **행 단위**로
  # 판정하는 근거다: 키가 사라졌는가 · 그 행이 `at` 뒤에 갱신됐는가 · 갱신되지 않았는데 내용이
  # 달라졌는가를 가르려면 집계 해시 하나로는 안 된다. 운영 공고는 반입 전 1,660 행 규모라 작다.
  _psql_prod -At -F $'\t' -c "SELECT notice_number, notice_round, md5(o::text) FROM notice o" \
    >"$BEFORE_NOTICE_FILE"
  printf 'before_notice_rows %s\n' "$(command grep -c '' "$BEFORE_NOTICE_FILE")"
  _psql_prod -At <<SQL
SELECT 'candidates ' || count(*) FROM notice WHERE deadline_at > '${at}'::timestamptz;
SELECT 'opening_result ' || count(*) FROM opening_result;
SELECT 'opening_reserve_price ' || count(*) FROM opening_reserve_price;
SELECT 'prod_notice ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5(o::text) AS h FROM notice o) s;
SELECT 'prod_raw ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5(o::text) AS h FROM raw_observation o) s;
SQL
}

step_prod_promote() {
  [ -d "$STAGED_RUN_STATE" ] || _die "실행 상태 사본이 없다 — runstate-stage 가 먼저다" 3
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다 — 반입 완결을 셀 수 없다" 3
  _prod_preflight "승격"
  # **이미 승격됐으면 거부한다**(cr H-4) — 이 단계만 멱등이 아니었다.
  local already
  already="$(_psql_prod -At -c 'select count(*) from opening_result')"
  [ "${already:-0}" -eq 0 ] \
    || _die "운영 opening_result 에 이미 ${already} 행이 있다 — 이 단계는 다시 돌지 않는다(승격을 또 거는 것이 무해한지는 러너 내부가 정하고, 이 단계가 그것에 기대지 않는다). 상태는 prod-verify 로 잰다" 3
  # **반입이 완결됐는가** — 표 전체 행 수가 아니라 **반입 키의 존재**를 센다. 그래서 반입과 승격
  # 사이에 수집이 돌아 행이 늘어도 거짓 거부가 나지 않고, 「notice COPY 가 죽고 원문만 들어간」
  # 상태는 잡힌다(앞 판의 `> 1660` 문턱은 그 상태를 통과시켰고, 1660 은 애초에 다른 표의 수였다).
  _prod_import_complete_or_die
  _host_ready "$PROMOTE_MEM"
  _confirm "운영 스택에서 승격 일회 러너를 돌린다(운영 DB 에 opening_result 를 쓴다)"
  local ref rc
  ref="$(date '+%Y-%m-%d')"
  PROD_ONEOFF="${PROD_PROJ}-app-run-promote"
  # 이름이 **돌고 있는가**를 가른다(cr H-3) — 존재만 보면 「아직 도는 컨테이너」를 말하지 못한다.
  if _running_container "$PROD_ONEOFF"; then
    _die "일회 컨테이너 ${PROD_ONEOFF} 가 **아직 돌고 있다** — 그 run 이 끝나기를 기다린다(운영 DB 에 쓰는 중일 수 있다)" 3
  fi
  _have_container "$PROD_ONEOFF" \
    && _die "일회 컨테이너 이름 ${PROD_ONEOFF} 가 멈춘 채 남아 있다 — 'docker rm ${PROD_ONEOFF}' 로 치운 뒤 다시" 3
  _prod_trap_install
  # `BIDVECTOR_APP_MEM_LIMIT` — **이 한 호출에만** 한도를 올린다(vr B-1 = cr H-1). host 셸 env 가
  # compose 의 `--env-file` 보간을 이기므로 release 태그를 넘기는 그 자리에 한 칸 더 둔다.
  # **서비스 키 env 를 주지 않는다** — 승격은 조달청을 부르지 않는다(수집 래퍼와 다른 점).
  # **실행 상태는 사본을 원본 경로에 붙인다** — 6G 판정의 정본을 러너에 열지 않는다.
  # `--user`: 붙인 host 디렉터리의 소유자로 돈다. 이미지 기본 사용자(10001)로는 그 자리에 쓸 수 없고
  # `chown` 은 sudo 를, ACL 은 이 host 에 없는 `setfacl` 을 요구한다(둘 다 실측) — 알려진 제한.
  rc=0
  ( cd "$PROD_DIR" \
    && BIDVECTOR_RELEASE_TAG="$PROD_REL" BIDVECTOR_APP_MEM_LIMIT="$PROMOTE_MEM" \
      "${PROD_COMPOSE[@]}" run --rm --no-deps --pull never --name "$PROD_ONEOFF" \
      --user "$(id -u):$(id -g)" \
      -v "${STAGED_RUN_STATE}:${RUN_STATE_SRC}" \
      -e SPRING_MAIN_WEB_APPLICATION_TYPE=none \
      -e "JDK_JAVA_OPTIONS=-Xmx${HEAP} -XX:+ExitOnOutOfMemoryError" \
      app \
      --bidvector.opening-promote.mode=once \
      --bidvector.opening-promote.run-state-dir="$RUN_STATE_SRC" \
      --bidvector.opening-promote.reference-date="$ref" ) 2>&1 | tee "${LOGS}/prod-promote.log" || rc=$?
  trap - TERM INT HUP
  # **종료 코드를 열거로 닫는다**(cr L-6 · prod-collection.sh 선례). 러너의 다섯과 그 밖을 가르고,
  # 128+n 은 「쓰기가 있었을 수 있다」를 말한다.
  case "$rc" in
    0) ;;
    2) _die "승격이 INCOMPLETE(2)로 끝났다 — 끝 줄을 읽고 보고한다. 일부가 승격됐을 수 있다(prod-verify 로 잰다)" 5 ;;
    3) _die "승격이 ALREADY_RUNNING(3)으로 끝났다 — 다른 프로세스가 실행 상태를 쥐고 있다. 쓰기 0" 6 ;;
    4) _die "승격이 UNLOCKABLE(4)로 끝났다 — 실행 상태 사본의 경로·권한을 본다. 쓰기 0" 7 ;;
    137 | 143) _die "일회 컨테이너가 신호로 죽었다(${rc}) — 137 이면 cgroup OOM 이 가장 흔하다(--promote-mem 를 올린다). **운영 DB 쓰기가 일어났을 수 있다**: prod-verify 로 잰다" 8 ;;
    *) _die "승격이 예상 밖의 종료 코드 ${rc} 를 냈다 — docker 자신의 실패(125·126·127)이거나 러너의 새 코드다. **운영 DB 쓰기 여부는 prod-verify 로 잰다**" 9 ;;
  esac
  command grep -oE 'opening-promote (finished|skipped).*' "${LOGS}/prod-promote.log" | tail -1 \
    || _die "승격 끝 줄을 찾지 못했다 — ${LOGS}/prod-promote.log" 4
}

# 반입 상태를 센다 — **반입 키가 운영에 몇 개 있는가**다(표 전체 행 수가 아니다). 그래서 반입과
# 승격 사이에 수집이 돌아 행이 늘어도 거짓 판정이 나지 않고, 「공고가 빠진 반쪽」은 잡힌다.
# 키 목록은 원천(부분집합)에서 오고, 세는 자리는 운영의 TEMP 표다(세션 한정, 사용자 표 무변경).
# **전역에 쓴다 — 돌려주지 않는다**(cr N-3). 앞 판은 한 줄을 `read … < <(…)` 로 받았고, 그러면 안의
# `_die` 가 서브셸만 죽이고 이어진 `read` 의 EOF 가 `inherit_errexit` 로 **맨 exit 1** 이 됐다 —
# 종료 코드 규약(3 전제 · 4 단계 실패)이 그 자리에서 깨졌다. 지금은 같은 셸에서 전역에 쓰고
# `_die` 가 호출자의 셸을 그대로 죽인다.
IMP_WANT_OBS="" IMP_WANT_NOTICE="" IMP_HAVE_OBS="" IMP_HAVE_NOTICE=""
_prod_import_counts() {
  local want_obs want_notice have_obs have_notice
  want_obs="$(_psql_subset -At -c 'select count(*) from raw_observation')"
  want_notice="$(_psql_subset -At -c 'select count(*) from notice')"
  have_obs="$({
    printf 'CREATE TEMP TABLE k(observation_key text PRIMARY KEY);\nCOPY k FROM STDIN;\n'
    _psql_subset -At -c 'SELECT observation_key FROM raw_observation'
    printf '\\.\nSELECT count(*) FROM raw_observation r JOIN k USING (observation_key);\n'
  } | _psql_prod -At | tail -1)"
  have_notice="$({
    printf 'CREATE TEMP TABLE k(notice_number text, notice_round text);\nCOPY k FROM STDIN;\n'
    _psql_subset -At -c "SELECT notice_number || E'\t' || notice_round FROM notice"
    printf '\\.\nSELECT count(*) FROM notice n JOIN k USING (notice_number, notice_round);\n'
  } | _psql_prod -At | tail -1)"
  local n
  for n in "$want_obs" "$want_notice" "$have_obs" "$have_notice"; do
    case "$n" in '' | *[!0-9]*) _die "반입 상태를 세지 못했다(값 '${n}') — 판정 불가" 3 ;; esac
  done
  IMP_WANT_OBS="$want_obs" IMP_WANT_NOTICE="$want_notice"
  IMP_HAVE_OBS="$have_obs" IMP_HAVE_NOTICE="$have_notice"
}

_prod_import_complete_or_die() {
  _prod_import_counts
  local want_obs="$IMP_WANT_OBS" want_notice="$IMP_WANT_NOTICE"
  local have_obs="$IMP_HAVE_OBS" have_notice="$IMP_HAVE_NOTICE"
  [ "$have_obs" = "$want_obs" ] \
    || _die "반입이 완결되지 않았다 — 원문 키 ${have_obs}/${want_obs} 만 운영에 있다. prod-import 를 마친 뒤 승격한다" 3
  [ "$have_notice" = "$want_notice" ] \
    || _die "반입이 완결되지 않았다 — 공고 키 ${have_notice}/${want_notice} 만 운영에 있다(원문만 들어간 상태일 수 있다). rollback.md 로 간다" 3
  echo "prod-promote: 반입 완결 확인 — 원문 ${have_obs} · 공고 ${have_notice} 키가 운영에 있다"
}

# **판정은 축이 아니라 행 단위다**(vr R3-M1·M2 = cr R3-2·R3-3). 앞 판은 틈이 하나라도 있으면 그 축을
# 통째로 「판정 불가」로 접었고, 그래서 ⓐ 원문의 진짜 변조가 틈 한 행에 가려지고 ⓑ 수집의 재관측
# (UPDATE)이 공고 축을 거짓으로 붉히고 ⓒ 원래 후보의 소실이 틈 후보에 상쇄됐다. 지금은 원문은
# 적재 시각으로 원래 집합을 고정하고(append-only 라 정확하다), 공고는 키마다 가르고, 후보는 원래
# 집합과 반입 집합을 따로 센다 — **진짜 불일치가 틈에 가려지지 않는다.**
#
# **어긋나면 4 · 틈만 있으면 5 · 둘 다 없으면 0.** 진짜 불일치가 하나라도 있으면 4 가 이긴다.
step_prod_verify() {
  _running_container "$PG_SUBSET" || _die "부분집합 사본이 돌고 있지 않다 — 등식 3 의 상대가 없다" 3
  [ -f "$BEFORE_FILE" ] || _die "반입 전 값이 없다(${BEFORE_FILE}) — 등식 3·4 를 잴 수 없다" 3
  [ -f "$BEFORE_NOTICE_FILE" ] || _die "반입 전 공고 해시 목록이 없다(${BEFORE_NOTICE_FILE}) — 4b 를 행 단위로 잴 수 없다" 3
  _prod_preflight "검증"
  local before
  before="$(cat "$BEFORE_FILE")"
  local at before_open before_cand before_or before_orp before_raw_h before_notice_rows
  at="$(printf '%s\n' "$before" | awk '/^at /{sub(/^at /,""); print}')"
  before_open="$(printf '%s\n' "$before" | awk '/^import_open /{print $2}')"
  before_cand="$(printf '%s\n' "$before" | awk '/^candidates /{print $2}')"
  before_or="$(printf '%s\n' "$before" | awk '/^opening_result /{print $2}')"
  before_orp="$(printf '%s\n' "$before" | awk '/^opening_reserve_price /{print $2}')"
  # **계수와 해시를 함께** 비교한다 — 측정 쪽(`prod_raw_original`)이 둘을 함께 내므로 해시만 뽑으면
  # 영원히 불일치다(실측으로 잡았다). 함께 보는 것이 더 세기도 하다(행 수 변화도 잡는다).
  before_raw_h="$(printf '%s\n' "$before" | awk '/^prod_raw /{print $2" "$3}')"
  before_notice_rows="$(printf '%s\n' "$before" | awk '/^before_notice_rows /{print $2}')"
  [ -n "$at" ] && [ -n "$before_cand" ] && [ -n "$before_or" ] && [ -n "$before_raw_h" ] \
    || _die "반입 전 값을 읽지 못했다 — ${BEFORE_FILE} 가 손상됐다" 3
  [ "$(command grep -c '' "$BEFORE_NOTICE_FILE")" = "$before_notice_rows" ] \
    || _die "반입 전 공고 해시 목록의 줄 수가 기록과 다르다 — ${BEFORE_NOTICE_FILE} 가 손상됐다" 3

  local mismatch=0 gap=0

  echo "== 등식 3 — 운영의 **차분** == 예행(부분집합) =="
  local p s
  p="$(_canonical_digest_delta "$before_or" "$before_orp")" || p=""
  if [ -z "$p" ]; then
    echo "등식 3: **판정 불가** — 반입 전 운영에 canonical 행이 있었다(opening_result ${before_or} · opening_reserve_price ${before_orp})" >&2
    gap=$(( gap + 1 ))
  else
    s="$(_canonical_digest subset)"
    printf 'prod(차분):\n%s\nsubset:\n%s\n' "$p" "$s"
    if [ "$p" = "$s" ]; then echo "등식 3: 같다"; else
      echo "등식 3: **다르다**" >&2
      mismatch=$(( mismatch + 1 ))
    fi
  fi

  # **한 세션에서 한 번에 잰다**(cr R3-6). 앞 판은 3.15M 키를 네 세션에 밀어넣어 왕복이 넷이고 실패
  # 기회도 넷이었다. 지금은 반입 키와 반입 전 공고 해시를 한 번 올리고 질의 아홉을 함께 돈다.
  local m
  m="$(_prod_verify_measure "$at")" \
    || _die "검증 질의가 실패했다 — 판정 불가(아무것도 바꾸지 않았다)" 3
  printf '%s\n' "$m"

  local raw_h raw_gap notice_missing notice_changed notice_gap_update notice_gap_insert
  local cand_original cand_imported ins_prod ins_subset
  raw_h="$(_m_val "$m" prod_raw_original)"
  raw_gap="$(_m_val "$m" prod_raw_gap)"
  notice_missing="$(_m_val "$m" notice_missing)"
  notice_changed="$(_m_val "$m" notice_changed)"
  notice_gap_update="$(_m_val "$m" notice_gap_update)"
  notice_gap_insert="$(_m_val "$m" notice_gap_insert)"
  cand_original="$(_m_val "$m" cand_original)"
  cand_imported="$(_m_val "$m" cand_imported)"
  ins_prod="$(_m_val "$m" imported_inserted_at)"
  ins_subset="$(_psql_subset -At -c "select min(inserted_at)||'|'||max(inserted_at)||'|'||count(*) from raw_observation")"

  echo "== 등식 4b(원문) — 기준 시각 시점의 원래 행 집합 =="
  # **원문은 append-only** 라 「기준 시각 시점의 원래 행」이 `inserted_at <= at` AND 반입 키 밖으로 **언제든
  # 정확히 재구성된다**(vr R3-M1 ⓐ). 그래서 이 축은 **틈과 무관하게 판정한다** — 틈 행은
  # `inserted_at > at` 이라 애초에 들어오지 않는다. 앞 판은 틈이 있으면 이 축을 통째로 「판정 불가」로
  # 접었고, 그것은 가려질 이유가 없는 마스킹이었다.
  if [ "$raw_h" = "$before_raw_h" ]; then
    echo "등식 4b(원문): 같다 (틈 원문 ${raw_gap} 행은 집합 밖이다)"
  else
    echo "등식 4b(원문): **다르다**(반입 전 ${before_raw_h} · 지금 ${raw_h}) — 틈과 무관한 판정이다" >&2
    mismatch=$(( mismatch + 1 ))
  fi

  echo "== 등식 4b(공고) — **키마다** 판정 =="
  # 공고는 UPDATE 가 있는 표다(수집의 재관측이 `revision`·`updated_at` 을 올린다). 그래서 축이 아니라
  # **행**으로 가른다(vr R3-M2 = cr R3-2).
  #   · 키가 사라졌다 → 불일치(이 slice 는 DELETE 를 하지 않는다)
  #   · 있고 `updated_at <= at` 인데 해시가 다르다 → 불일치
  #   · `updated_at > at` → 「틈 사이 갱신」으로 세고 **그 행만** 판정에서 뺀다
  # **그 뺌이 무엇을 포기하는지 적는다**: 수집의 재관측과 「그 사이의 다른 갱신」을 구별할 수 없다.
  printf '  사라진 키 %s · 갱신 없이 내용이 다른 키 %s · 틈 사이 갱신 %s · 틈 사이 삽입 %s\n' \
    "$notice_missing" "$notice_changed" "$notice_gap_update" "$notice_gap_insert"
  if [ "$notice_missing" != "0" ]; then
    echo "등식 4b(공고): **다르다** — 반입 전 공고 ${notice_missing} 키가 사라졌다" >&2
    mismatch=$(( mismatch + 1 ))
  fi
  if [ "$notice_changed" != "0" ]; then
    echo "등식 4b(공고): **다르다** — ${notice_changed} 키가 기준 시각 뒤 갱신 없이 내용이 달라졌다" >&2
    mismatch=$(( mismatch + 1 ))
  fi
  if [ "$notice_missing" = "0" ] && [ "$notice_changed" = "0" ]; then
    echo "등식 4b(공고): 같다 — 판정한 키 $(( before_notice_rows - notice_gap_update )) / ${before_notice_rows}"
  fi
  if [ "$notice_gap_update" != "0" ]; then
    echo "  틈 사이 갱신 ${notice_gap_update} 키는 판정에서 뺐다 — 수집의 재관측과 다른 갱신을 구별할 수 없다(사람이 읽는다)" >&2
    gap=$(( gap + 1 ))
  fi
  [ "$notice_gap_insert" = "0" ] || gap=$(( gap + 1 ))
  [ "$raw_gap" = "0" ] || gap=$(( gap + 1 ))

  echo "== 등식 4a — 후보 수(원래 집합과 반입 집합을 따로) =="
  # **두 등식으로 가른다**(vr R3-M1 ⓒ). 하나로 합치면 「원래 후보 하나가 사라지고 틈 후보가 하나
  # 들어온」 상태가 순 0 이라 「같다」로 보인다.
  printf '  원래(created_at <= at) %s / 반입 전 기록 %s · 반입 집합 %s / 원천 기록 %s\n' \
    "$cand_original" "$before_cand" "$cand_imported" "$before_open"
  if [ "$cand_original" = "$before_cand" ]; then echo "등식 4a(원래): 같다"; else
    echo "등식 4a(원래): **다르다** — 틈 삽입과 무관한 판정이다" >&2
    mismatch=$(( mismatch + 1 ))
  fi
  if [ "$cand_imported" = "$before_open" ]; then echo "등식 4a(반입): 같다"; else
    echo "등식 4a(반입): **다르다**" >&2
    mismatch=$(( mismatch + 1 ))
  fi

  echo "== 4d — 반입한 원문의 적재 시각이 보존됐다(D-16A0-3) =="
  printf '  부분집합 %s · 운영(반입 키) %s\n' "$ins_subset" "$ins_prod"
  if [ "$ins_subset" = "$ins_prod" ]; then echo "4d: 같다"; else
    echo "4d: **다르다** — 적재 시각이 덮였거나 반입이 불완전하다" >&2
    mismatch=$(( mismatch + 1 ))
  fi

  echo "== 4c — 공개 health =="
  if "${REPO_ROOT}/tools/prod-health.sh" --env-file "$PROD_ENV" --public; then
    echo "4c: OK"
  else
    echo "4c: **prod-health 가 비-0 이다**" >&2
    mismatch=$(( mismatch + 1 ))
  fi

  # **진짜 불일치가 하나라도 있으면 4 가 이긴다.** 틈이 그것을 가리지 않는다.
  if [ "$mismatch" -ne 0 ]; then
    _die "완료 기준 ${mismatch} 건이 **어긋났다** — 위 줄을 읽고 보고한다(틈으로 판정에서 뺀 축 ${gap} 건은 별도)" 4
  fi
  if [ "$gap" -ne 0 ]; then
    _die "불일치는 **0** 이고 틈으로 판정에서 뺀 축이 ${gap} 건이다 — 그 행들은 반입 전 기록에도, 반입 키에도 없다(틈 사이 수집). **백업 복원이 필요하다는 뜻이 아니다**: 그 수를 사람이 읽고 판단하거나, 그 행의 출처를 확인한 뒤 'prod-verify' 를 다시 돌린다(prod-run 은 승격 가드에 막힌다)" 5
  fi
  echo "prod-verify: 등식 3·4 가 모두 섰다"
}

# `<이름> <값…>` 줄에서 값을 뽑는다 — 측정과 판정을 가르는 자리다.
_m_val() {
  printf '%s\n' "$1" | awk -v k="$2" '$1==k {sub("^"k" ",""); print; exit}'
}

# **한 세션 · 한 번의 키 전송**(cr R3-6). 반입 키와 반입 전 공고 해시를 올린 뒤 질의 아홉을 돈다.
# 운영 쪽 쓰기는 TEMP 표 둘뿐이고 세션이 끝나면 사라진다.
_prod_verify_measure() {
  local at="$1"
  {
    printf 'CREATE TEMP TABLE k(observation_key text PRIMARY KEY);\n'
    printf 'COPY k FROM STDIN;\n'
    _psql_subset -At -c 'SELECT observation_key FROM raw_observation'
    printf '\\.\n'
    printf 'CREATE TEMP TABLE nb(notice_number text, notice_round text, h text, PRIMARY KEY(notice_number, notice_round));\n'
    printf 'COPY nb FROM STDIN;\n'
    cat "$BEFORE_NOTICE_FILE"
    printf '\\.\n'
    cat <<SQL
SELECT 'prod_raw_original ' || count(*) || ' ' || coalesce(md5(string_agg(h, E'\n' ORDER BY h)), 'empty')
  FROM (SELECT md5(o::text) AS h FROM raw_observation o
         WHERE o.inserted_at <= '${at}'::timestamptz
           AND NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = o.observation_key)) s;
SELECT 'prod_raw_gap ' || count(*) FROM raw_observation o
 WHERE o.inserted_at > '${at}'::timestamptz
   AND NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = o.observation_key);
SELECT 'notice_missing ' || count(*) FROM nb
 WHERE NOT EXISTS (SELECT 1 FROM notice n WHERE n.notice_number = nb.notice_number AND n.notice_round = nb.notice_round);
SELECT 'notice_changed ' || count(*) FROM nb
  JOIN notice n ON n.notice_number = nb.notice_number AND n.notice_round = nb.notice_round
 WHERE n.updated_at <= '${at}'::timestamptz AND md5(n::text) <> nb.h;
SELECT 'notice_gap_update ' || count(*) FROM nb
  JOIN notice n ON n.notice_number = nb.notice_number AND n.notice_round = nb.notice_round
 WHERE n.updated_at > '${at}'::timestamptz;
SELECT 'notice_gap_insert ' || count(*) FROM notice n
 WHERE n.created_at > '${at}'::timestamptz
   AND NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = n.observation_key);
SELECT 'cand_original ' || count(*) FROM notice n
 WHERE n.created_at <= '${at}'::timestamptz AND n.deadline_at > '${at}'::timestamptz
   AND NOT EXISTS (SELECT 1 FROM k WHERE k.observation_key = n.observation_key);
SELECT 'cand_imported ' || count(*) FROM notice n
 WHERE n.deadline_at > '${at}'::timestamptz
   AND EXISTS (SELECT 1 FROM k WHERE k.observation_key = n.observation_key);
SELECT 'imported_inserted_at ' || coalesce(min(r.inserted_at)::text, 'none') || '|' || coalesce(max(r.inserted_at)::text, 'none') || '|' || count(*)
  FROM raw_observation r JOIN k USING (observation_key);
SQL
  } | _psql_prod -At
}

# **운영 실행의 정상 경로**(vr R2-M1 = cr N-1 ⓐ). 한 프로세스가 프로젝트 잠금을 쥔 채
# `import → promote → verify` 를 차례로 돈다 — 그래서 **틈이 아예 없다**: 세 단계 사이에 타이머가
# 들어올 수 없고(그쪽 래퍼가 같은 잠금에서 경합 4 로 미룬다 — 경보가 울지 않는다) 4a·4b 의 기준선과
# 검증이 같은 창 안에서 선다.
#
# **고아 잠금 걱정이 서지 않는 이유**: flock 은 **이 프로세스의 fd** 가 쥐므로 프로세스가 죽으면
# 커널이 놓는다. 세 단계가 각자 `_prod_preflight` 를 부르지만 잠금은 `_prod_acquire_locks` 의 표식이
# **한 번만** 쥐게 한다 — 같은 파일을 다시 열어 `flock` 하면 같은 프로세스에서도 거부되기 때문이다(실측).
#
# 개별 단계는 **재개용**으로 남는다. 그때는 단계 사이에 수집이 들 수 있고 `prod-verify` 가 그것을
# **행 단위로** 가른다(판정 불가는 그 행만 빼고, 진짜 불일치는 가리지 않는다).
#
# **가장 엄한 전제를 맨 앞에서 한 번 잰다**(cr R3-1 = vr R3-L1). 앞 판은 세 단계를 그냥 차례로 불렀고
# 하위 단계가 각자 자기 전제를 다시 봤다 — 그래서 ⓐ 메모리 문턱이 import(6 GB)와 promote(한도+2 GB)로
# 달라 **3.15M 행을 커밋한 뒤** 더 엄한 문턱에서 죽을 수 있었고 ⓑ 창 가드가 단계마다 재평가되어
# 06:55 에 시작한 run 이 커밋 뒤 07:10 에 걸렸다. 중단되면 운영자는 재개 경로로 밀려나고 그 경로가
# 바로 틈이 생기는 자리다 — 즉 `prod-run` 이 없애려던 틈을 스스로 다시 만들었다.
#
# 표식은 잠금 표식과 같은 패턴으로 **최상위에서 0 으로 초기화**되므로 밖에서 주입할 수 없다.
PROD_RUN_PRECHECKED=0
# 세 단계 합산 소요의 상한(분) — 실측(전송 ≈3분 · 승격 ≈3분 · 검증 수분)에 여유를 둔 값이다.
PROD_RUN_MINUTES=25

step_prod_run() {
  echo "prod-run: 정상 경로 — 한 잠금 안에서 import → promote → verify 를 차례로 돈다"
  # 맨 앞에서 한 번: **승격의** 메모리 문턱 + 합산 소요만큼의 창 여유.
  _host_ready "$PROMOTE_MEM" "$PROD_RUN_MINUTES"
  PROD_RUN_PRECHECKED=1
  step_prod_import
  step_prod_promote
  step_prod_verify
  echo "prod-run: 셋이 모두 끝났다"
}

# 운영의 canonical 행을 **차분**으로 센다 — 반입 전 수를 빼서 이 승격이 만든 집합만 본다.
# 반입 전 수가 0 이면 전체가 곧 차분이다(오늘 운영이 그렇다). 0 이 아니면 집합 자체는 가를 수 없으므로
# **그 사실을 말하고 거부한다** — 조용히 전체를 비교해 거짓 불일치를 내지 않는다.
_canonical_digest_delta() {
  local before_or="$1" before_orp="$2"
  if [ "${before_or:-0}" != "0" ] || [ "${before_orp:-0}" != "0" ]; then
    echo "등식 3 을 차분으로 잴 수 없다 — 반입 전 운영에 canonical 행이 있었다(opening_result ${before_or} · opening_reserve_price ${before_orp}). 그 집합과 이 승격의 산출을 가르는 축이 없다" >&2
    return 1
  fi
  _canonical_digest prod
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

# **운영 백업이 있으면 추가 플래그 없이는 거절한다**(cr L-3). 그 프롬프트는 운영 되돌림의 유일한
# 원천을 파괴하기 전에 사람이 읽는 마지막 글인데, 앞 판의 문면은 백업을 말하지 않았다.
step_cleanup_work() {
  if [ -f "${BACKUP_DIR}/manifest.json" ] && [ "${ALLOW_BACKUP_DELETE}" -ne 1 ]; then
    _die "작업 디렉터리에 **운영 DB 백업**이 있다(${BACKUP_DIR}) — 그것이 반입의 유일한 되돌림 원천이다(rollback.md §2). 되돌릴 필요가 없다고 판단했으면 '--delete-prod-backup' 을 함께 준다" 3
  fi
  if [ -f "${BACKUP_DIR}/manifest.json" ]; then
    _confirm "작업 디렉터리(${WORK})를 지운다 — 예행 산출·로그와 **운영 DB 백업(되돌림의 유일한 원천)**이 함께 사라진다"
  else
    _confirm "작업 디렉터리(${WORK})를 지운다 — 예행 산출과 로그가 사라진다(운영 백업은 없다)"
  fi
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
    --promote-mem)
      shift
      [ $# -ge 1 ] || _usage
      PROMOTE_MEM="$1"
      ;;
    --delete-prod-backup) ALLOW_BACKUP_DELETE=1 ;;
    *) _usage ;;
  esac
  shift
done

# **두 메모리 값의 꼴을 묶는다**(cr N-4). `PROMOTE_MEM` 은 `_mem_mb` 가 묶었는데 `HEAP` 은 묶이지
# 않고 `-Xmx${HEAP}` 로 그대로 갔다 — `--heap 14`(g 누락)는 `-Xmx14`(14 바이트)가 되어 JVM 이
# 불투명하게 기동 실패한다. `_mem_mb` 를 버리는 호출로 꼴만 본다.
_mem_mb "$HEAP" >/dev/null
_mem_mb "$PROMOTE_MEM" >/dev/null
[ "$(_mem_mb "$PROMOTE_MEM")" -gt "$(_mem_mb "$HEAP")" ] \
  || _die "컨테이너 한도(--promote-mem ${PROMOTE_MEM})가 힙(--heap ${HEAP})보다 크지 않다 — cgroup 이 JVM 을 커널 SIGKILL 로 죽인다(실측 137)" 2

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
  prod-run) step_prod_run ;;
  prod-backup) step_prod_backup ;;
  prod-import) step_prod_import ;;
  prod-promote) step_prod_promote ;;
  prod-verify) step_prod_verify ;;
  cleanup) step_cleanup ;;
  cleanup-work) step_cleanup_work ;;
  *) _usage ;;
esac

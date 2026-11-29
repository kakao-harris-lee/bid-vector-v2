#!/usr/bin/env bash
# M6/6B-2 D-3 — 백업·복원·되돌림 리허설. 두 축을 **각각** 실측한다.
#
#   (i)  마이그레이션 되돌림 = **forward-fix**. 임시 V18(열 추가)을 적용한 뒤 임시
#        V19(DROP COLUMN)로 되돌리고, 스키마·데이터가 돌아오되 **이력에는 V18·V19 가
#        남는 것**을 단언한다. 남는 것이 forward-fix 의 성질이다 — 되돌림은 이력을 지우는
#        것이 아니라 앞으로 한 발 더 가는 것이다(Flyway community 에 undo 는 없다).
#   (ii) 데이터 손실 = **백업 복원**. 쓰기 왕복이 남긴 값을 복원본에서 지우고(TRUNCATE),
#        없어진 것을 확인한 뒤 같은 백업으로 다시 복원해 값이 돌아옴을 단언한다.
#
# **자기 생성 자원만 만지고 파괴한다**(D-6B2-3). 원본은 인자로 받은 compose 파일의
# 서비스로만 지목하고(전역 이름 조회를 쓰지 않는다) **읽기만 한다** — 원본에 대한 파괴
# 명령이 이 스크립트에 없다. 쓰기와 파괴는 전부 이 실행이 만든 컨테이너 안에서 일어나고,
# 그 컨테이너는 `--network none` 에 호스트 포트 publish 가 없으며 이 실행의 표식을 라벨로
# 단다. 시작 전에 만들 이름이 호스트의 기존 컨테이너 이름과 교차 0 임을 확인한다.
#
# Flyway 호출은 **production 에 가장 가까운 조건**으로 한다 — 앱 이미지가 이미 풀어 둔
# `/application/lib` 를 그대로 classpath 로 쓰므로 Flyway·방언·JDBC 드라이버가 출하본과
# 같은 바이트이고, 설정도 출하 구성(`PersistenceWiring.ownerMigration`)과 같이 location 하나
# 밖에는 전부 기본값이다(validateOnMigrate · cleanDisabled · baselineOnMigrate=false).
#
# **남는 차이는 하나다**: 출하 구성은 migration 연결에 잠금 대기 상한을 `initSql` 로 깔고
# (M9/ops-migrations — 파일의 `SET LOCAL` 선언을 잊어도 그 값이 깔리게 한다) 아래 호출자는
# 그것을 주지 않는다. 그 값이 깎는 것은 **다른 세션이 쥔 잠금을 기다리는 시간**이고, 이
# 리허설은 자기가 만든 컨테이너 안에서 배타적으로 돌아 기다릴 상대가 없다 — 거동 차이 0 이다
# (그 축을 재는 자리는 `MigrationLockBoundTest`·`MigrationLockTimeoutTest` 다).
#
# 앱을 기동하지 않는 이유는
# 둘이다: 기동은 비싸고, bootJar 안에 봉인된 `classpath:db/migration` 에는 임시 V18·V19 를
# 넣을 수 없다. Flyway CLI 는 이 저장소에 없고 flyway-core 에는 main 이 없다.
#
# **마이그레이션 자리가 둘이다.** `/jvm/migrations`(이 checkout 의 사본)와 `/application/lib` 의
# 앱 jar 가 **둘 다** `db/migration` 을 담고, Flyway 는 classpath 순서와 무관하게 둘 다 읽는다.
# 같은 버전이 서로 다른 바이트로 둘 있으면 「Found more than one migration with version N」으로
# **거부**한다 — 즉 빌드된 이미지가 checkout 과 어긋나면 어느 순서에서든 fail-closed 이고,
# 순서는 바이트가 같을 때 어느 쪽이 먼저 열리는가를 정할 뿐이다. checkout 을 앞에 두는 것은
# 「이 checkout 이 정본」이라는 의도를 코드에 남기는 선택이지 그 자체가 탐지 장치는 아니다
# (2026-10-05 code-review R-2 · verifier R2-L-1 — 앞 판의 「체크섬에서 붉어진다」 서술은 틀렸다).
#
# 종료 코드: 2 도구·전제 부재 · 3 사용법·대상 오류 · 1 단언 실패.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
MIGRATION_SRC="$REPO_ROOT/adapters/src/main/resources/db/migration"
PROBE_COLUMN="rehearsal_probe"
LABEL_KEY="bidvector.rehearsal"

_die() { echo "db-rehearsal: $1" >&2; exit "${2:-1}"; }
_step() { echo "-- db-rehearsal: $1"; }

[ "$#" -eq 2 ] || {
  echo "usage: tools/db-rehearsal.sh <compose-file> <postgres-service>" >&2
  exit 3
}
COMPOSE_FILE="$1"
SERVICE="$2"

for tool in docker jq javac sha256sum openssl realpath; do
  command -v "$tool" >/dev/null 2>&1 || _die "$tool 이 필요하다" 2
done

WORK="$(mktemp -d)"
RESTORE_CONTAINER=""
RUN_ID=""
_cleanup() {
  if [ -n "$RESTORE_CONTAINER" ]; then
    # 파괴 대상이 **이 실행의 라벨을 단 컨테이너**인지 한 번 더 확인하고 지운다.
    if [ "$(docker inspect -f "{{index .Config.Labels \"$LABEL_KEY\"}}" "$RESTORE_CONTAINER" 2>/dev/null || true)" = "$RUN_ID" ]; then
      docker rm -f -v "$RESTORE_CONTAINER" >/dev/null 2>&1 || true
    fi
  fi
  rm -rf "$WORK"
}
trap _cleanup EXIT

# ---- 0. 사전 단언(D-6B2-3) ---------------------------------------------------------
PROJECT="$(docker compose -f "$COMPOSE_FILE" config --format json | jq -r '.name')" \
  || _die "compose 파일을 해석하지 못했다: $COMPOSE_FILE" 3
[ -n "$PROJECT" ] && [ "$PROJECT" != "null" ] \
  || _die "compose 파일이 프로젝트 이름을 들지 않는다 — top-level name: 이 필요하다" 3

# ④ compose **파일 자체**에 top-level `name:` 선언이 있는지를 본다. `config` 의 결과로는 이것을
# 구별할 수 없다 — 선언이 없으면 compose 가 디렉터리 basename 을 돌려주므로 값은 늘 비어 있지
# 않다. 선언이 사라지면 프로젝트 이름이 checkout 위치에 좌우되고, 이 리허설의 격리 서술이
# 통째로 흔들린다(PR #61 리뷰 D).
grep -qE '^name:[[:space:]]*[^[:space:]]' "$COMPOSE_FILE" \
  || _die "compose 파일에 top-level name: 선언이 없다 — 프로젝트 이름이 디렉터리에 좌우된다" 3

SOURCE="$(docker compose -f "$COMPOSE_FILE" ps -q "$SERVICE" 2>/dev/null || true)"
[ -n "$SOURCE" ] || _die "compose 프로젝트 '$PROJECT' 에 동작 중인 '$SERVICE' 가 없다" 3
[ "$(printf '%s\n' "$SOURCE" | wc -l)" -eq 1 ] || _die "'$SERVICE' 가 하나가 아니다" 3

# 원본이 **이 compose 파일에서 뜬 것인지**를 구조로 단언한다. 프로젝트 **이름** 대조로는 닫히지
# 않는다 — 이름은 `COMPOSE_PROJECT_NAME`·`-p` 로 자유롭게 갈리고 D-6B2-5 ② 가 worktree 분리에
# 바로 그 축을 권하므로, 이름이 같다는 사실은 남의 환경을 배제하지 못한다. compose 가 컨테이너에
# 박는 `com.docker.compose.project.config_files` 는 **그것을 만든 파일의 경로**다. 그래서 이름을
# 어떻게 바꿔 띄웠든 자기 파일로 뜬 것만 통과하고, 다른 저장소·다른 compose 파일의 컨테이너는
# 이름이 무엇이든 거부된다(2026-10-05 verifier M-2).
COMPOSE_REAL="$(realpath "$COMPOSE_FILE")" \
  || _die "compose 파일 경로를 풀지 못했다: $COMPOSE_FILE" 3

_origin_matches() {
  local line
  while IFS= read -r line; do
    [ -n "$line" ] || continue
    if [ "$(realpath -m "$line" 2>/dev/null || printf '%s' "$line")" = "$COMPOSE_REAL" ]; then
      return 0
    fi
  done <<EOF
$(printf '%s' "$1" | tr ',' '\n')
EOF
  return 1
}

SOURCE_ORIGIN="$(docker inspect --type container -f '{{json .Config.Labels}}' "$SOURCE" \
  | jq -r --arg k com.docker.compose.project.config_files \
      'if (type == "object") and has($k) then .[$k] else "" end')" \
  || _die "원본 컨테이너의 라벨을 읽지 못했다" 3
[ -n "$SOURCE_ORIGIN" ] \
  || _die "원본 컨테이너에 compose 출처 라벨이 없다 — compose 가 만든 서비스가 아니다" 3
_origin_matches "$SOURCE_ORIGIN" \
  || _die "원본 '$SERVICE' 를 만든 compose 파일이 인자와 다르다 — 남의 환경이다" 3

RUN_ID="6b2-$(date +%Y%m%d%H%M%S)-$$"
RESTORE_CONTAINER="${PROJECT}-rehearsal-${RUN_ID}"
existing="$(docker ps -a --format '{{.Names}}' | wc -l)"
if docker ps -a --format '{{.Names}}' | grep -Fxq "$RESTORE_CONTAINER"; then
  _die "만들려는 이름이 기존 컨테이너와 겹친다: $RESTORE_CONTAINER" 3
fi
_step "사전 단언 — 원본 $PROJECT/$SERVICE(이 compose 파일이 만든 것 · 읽기 전용) · 만들 이름 교차 0(기존 ${existing}개) · 표식 $RUN_ID"

# 복원 대상 이미지는 compose 파일이 아니라 **도는 원본 컨테이너**에서 읽는다. 출처 라벨은 쉼표로
# 이어진 여러 파일일 수 있고(이 호스트에 실제 사례가 있다) 그중 하나만 맞아도 통과하므로,
# `-f a -f b` 로 뜬 환경을 `-f a` 로 지목하면 override 가 바꾼 이미지를 파일 쪽에서는 못 본다.
# 컨테이너에서 읽으면 복원본이 늘 원본과 같은 판 postgres 다(2026-10-05 code-review R-5).
# `APP_IMAGE` 는 파일에서 읽는다 — 원본 환경에 앱 컨테이너가 없을 수 있다.
IMAGE="$(docker inspect --type container -f '{{.Config.Image}}' "$SOURCE")" \
  || _die "원본 컨테이너의 이미지를 읽지 못했다" 3
APP_IMAGE="$(docker compose -f "$COMPOSE_FILE" config --format json | jq -r '.services.app.image')" \
  || _die "compose 파일에서 앱 이미지를 읽지 못했다" 3
[ -n "$IMAGE" ] && [ "$IMAGE" != "null" ] || _die "'$SERVICE' 의 이미지를 읽지 못했다" 3
docker image inspect "$APP_IMAGE" >/dev/null 2>&1 \
  || _die "앱 이미지 '$APP_IMAGE' 가 없다 — ':app:bootJar' 와 app.Dockerfile 빌드를 먼저 돌린다" 2

SUPERUSER="$(docker exec "$SOURCE" printenv POSTGRES_USER)" \
  || _die "원본 컨테이너에서 POSTGRES_USER 를 읽지 못했다 — postgres 컨테이너가 맞는가" 3
SOURCE_DB="$(docker exec "$SOURCE" printenv POSTGRES_DB)" \
  || _die "원본 컨테이너에서 POSTGRES_DB 를 읽지 못했다" 3

_src_psql() {
  docker exec -i "$SOURCE" psql -X -q -t -A -v ON_ERROR_STOP=1 -U "$SUPERUSER" -d "$SOURCE_DB" -c "$1"
}
_tgt_psql() {
  docker exec -i "$RESTORE_CONTAINER" psql -X -q -t -A -v ON_ERROR_STOP=1 -U "$SUPERUSER" -d "$1" -c "$2"
}

# ---- 1. 백업 ----------------------------------------------------------------------
"$SCRIPT_DIR/db-backup.sh" "$SOURCE" "$WORK/backup"

# 스캔이 **섰는지**를 먼저 본다. 앞 판은 grep 의 모든 비-0 을 `|| true` 로 삼켜, 패턴 파일이
# 없거나(exit 2) 읽기 오류가 나도 「0건」으로 읽혔다. 0·1 만 정상이고 그 밖은 스캔이 돌지 않은
# 것이다. `-a` 로 바이너리 덤프도 텍스트로 훑는다 — 그러지 않으면 매치가 stderr 의 한 줄로만
# 나와 셈에 들어오지 않는다(PR #61 리뷰 C).
# **그 파일에 `#` 주석 줄을 두지 않는다**(M15/15I): `grep -f` 는 모든 줄을 패턴으로 읽으므로
# `#` 로 시작하는 설명 한 줄이 「`#` 를 담은 모든 줄」에 매치하는 패턴이 된다 — 그 순간 이
# 스캔이 백업 전체를 잡고 리허설이 영구히 붉는다. 패턴의 사유는 정책 파일이 아니라
# `LeakPatternGateTask` KDoc 과 slice evidence 가 든다. 같은 이유로 꼴 경계는 `\b` 가 아니라
# 명시적 비숫자(`[^0-9]`)로 적는다 — `\b` 는 이 grep(로캘 의존)과 Java 게이트(ASCII)에서 뜻이
# 달라져 같은 줄을 한쪽만 잡는다(r1 cr M-1 실측).
LEAK_PATTERNS="$REPO_ROOT/config/quality/leak-patterns.txt"
[ -r "$LEAK_PATTERNS" ] || _die "누출 패턴 파일을 읽을 수 없다: $LEAK_PATTERNS" 2
leak_scan="$(grep -rniEa -f "$LEAK_PATTERNS" "$WORK/backup")" && leak_rc=0 || leak_rc=$?
case "$leak_rc" in
  0 | 1) ;;
  *) _die "누출 스캔이 코드 ${leak_rc} 로 끝났다 — 스캔이 서지 않았다" 2 ;;
esac
leak_hits="$(printf '%s\n' "$leak_scan" | grep -c . || true)"
[ "$leak_hits" -eq 0 ] || _die "백업 산출물이 누출 패턴에 걸린다(${leak_hits}건)" 1
_step "백업 산출물 누출 스캔 0건"

# ---- 2. 복원(등식 셋) --------------------------------------------------------------
"$SCRIPT_DIR/db-restore.sh" "$WORK/backup" "$RESTORE_CONTAINER" "$IMAGE" restore_1 "$RUN_ID"

# ---- 3. Flyway 호출 자리 ------------------------------------------------------------
JVM="$WORK/jvm"
mkdir -p "$JVM/classes" "$JVM/migrations/db/migration"
cp "$MIGRATION_SRC"/V*.sql "$JVM/migrations/db/migration/"

# 프로브 버전을 **복사한 파일에서 도출한다.** 고정 V18/V19 를 쓰면 실제 V18 이 들어오는 날
# 같은 버전이 둘이 되어 리허설이 「more than one migration」으로 붉어진다 — 리허설이 자기
# 때문에 깨지는 자리다(PR #61 리뷰 A). 파일명 뒷부분과 DROP 대상 열 이름은 그대로 둔다.
PROBE_BASE="$(ls "$JVM/migrations/db/migration"/V*.sql \
  | sed -E 's#.*/V([0-9]+)__.*#\1#' | sort -n | tail -1)"
case "$PROBE_BASE" in
  '' | *[!0-9]*) _die "복사한 마이그레이션에서 최대 버전을 읽지 못했다: '$PROBE_BASE'" 1 ;;
esac
PROBE_ADD=$((PROBE_BASE + 1))
PROBE_FIX=$((PROBE_BASE + 2))
cat > "$JVM/RehearsalFlyway.java" <<'JAVA'
import org.flywaydb.core.Flyway;

/**
 * 출하 마이그레이션 구성(PersistenceWiring.ownerMigration)과 같은 설정으로 Flyway 를 부른다 —
 * location 하나 밖에는 전부 기본값이다. 유일한 차이(잠금 대기 상한 initSql)와 그것이 여기서
 * 거동을 바꾸지 않는 이유는 이 스크립트 머리말이 든다.
 */
public final class RehearsalFlyway {
    public static void main(String[] args) {
        Flyway flyway = Flyway.configure()
                // 암호를 넘기지 않는다. 접속은 복원 컨테이너의 netns 안 루프백이고 공식
                // postgres 이미지의 pg_hba 가 그 경로를 trust 로 두므로 서버가 묻지 않는다.
                .dataSource(args[1], args[2], null)
                .locations("classpath:db/migration")
                .load();
        switch (args[0]) {
            case "validate" -> {
                flyway.validate();
                System.out.println("validate ok");
            }
            case "migrate" -> System.out.println("migrate applied=" + flyway.migrate().migrationsExecuted);
            default -> {
                System.err.println("unknown command " + args[0]);
                System.exit(2);
            }
        }
    }
}
JAVA

flyway_jar="$(docker run --rm --entrypoint sh "$APP_IMAGE" -c 'ls /application/lib/flyway-core-*.jar' | tr -d '\r')" \
  || _die "앱 이미지에서 flyway-core 를 찾지 못했다" 2
# `printf '%s\n' ""` 은 한 줄을 내므로 `wc -l` 로는 **빈 값도 1 로 읽힌다** — 단언이 읽히는
# 대로 재지 않았다(2026-10-05 code-review G-8). 비어 있지 않음을 먼저 묻고, 셈은 `grep -c .` 로 한다.
[ -n "$flyway_jar" ] || _die "앱 이미지에서 flyway-core 를 찾지 못했다" 2
[ "$(printf '%s\n' "$flyway_jar" | grep -c .)" -eq 1 ] || _die "앱 이미지의 flyway-core 가 하나가 아니다" 2
docker run --rm --entrypoint sh "$APP_IMAGE" -c "cat $flyway_jar" > "$JVM/flyway-core.jar" \
  || _die "flyway-core 를 꺼내지 못했다" 2
javac --release 21 -nowarn -cp "$JVM/flyway-core.jar" -d "$JVM/classes" "$JVM/RehearsalFlyway.java" \
  || _die "Flyway 호출자를 컴파일하지 못했다" 1
chmod -R a+rX "$JVM"

# 복원 컨테이너의 netns 를 공유해 127.0.0.1 로 붙는다 — 호스트에도, 다른 네트워크에도
# 포트가 열리지 않는다. 공식 이미지의 pg_hba 가 루프백을 trust 로 두므로 자격 값이 없다.
_flyway() {
  docker run --rm --network "container:$RESTORE_CONTAINER" \
    --security-opt no-new-privileges:true -v "$JVM:/jvm:ro" \
    --entrypoint java "$APP_IMAGE" \
    -cp "/jvm/migrations:/jvm/classes:/application/lib/*" \
    RehearsalFlyway "$1" "jdbc:postgresql://127.0.0.1:5432/$2" "$SUPERUSER"
}

_flyway validate restore_1 >/dev/null || _die "복원본에서 Flyway validate 가 실패했다" 1
hist_rows="$(_tgt_psql restore_1 'select count(*) from flyway_schema_history')" \
  || _die "복원본의 이력 행 수를 읽지 못했다" 1
hist_top="$(_tgt_psql restore_1 'select version from flyway_schema_history order by installed_rank desc limit 1')" \
  || _die "복원본의 이력 최상위 버전을 읽지 못했다" 1
_step "복원본 Flyway validate 통과 — 이력 ${hist_rows}행 top ${hist_top}"

# ---- 4. (i) forward-fix 되돌림 ------------------------------------------------------
PROBE_ADD_SQL="$JVM/migrations/db/migration/V${PROBE_ADD}__rehearsal.sql"
cat > "$PROBE_ADD_SQL" <<SQL
ALTER TABLE notice ADD COLUMN $PROBE_COLUMN TEXT;
SQL
chmod a+r "$PROBE_ADD_SQL"
_flyway migrate restore_1 >/dev/null || _die "임시 V${PROBE_ADD} 적용이 실패했다" 1
[ "$(_tgt_psql restore_1 "select count(*) from information_schema.columns where table_name='notice' and column_name='$PROBE_COLUMN'")" = "1" ] \
  || _die "V${PROBE_ADD} 이 열을 더하지 않았다" 1

PROBE_FIX_SQL="$JVM/migrations/db/migration/V${PROBE_FIX}__rehearsal_forward_fix.sql"
cat > "$PROBE_FIX_SQL" <<SQL
ALTER TABLE notice DROP COLUMN $PROBE_COLUMN;
SQL
chmod a+r "$PROBE_FIX_SQL"
_flyway migrate restore_1 >/dev/null || _die "forward-fix V${PROBE_FIX} 적용이 실패했다" 1
_flyway validate restore_1 >/dev/null || _die "forward-fix 뒤 validate 가 실패했다" 1

[ "$(_tgt_psql restore_1 "select count(*) from information_schema.columns where table_name='notice' and column_name='$PROBE_COLUMN'")" = "0" ] \
  || _die "forward-fix 뒤에도 열이 남아 있다" 1
applied="$(_tgt_psql restore_1 "select string_agg(version, ',' order by installed_rank) from flyway_schema_history where version in ('${PROBE_ADD}','${PROBE_FIX}')")" \
  || _die "되돌린 뒤 이력을 읽지 못했다" 1
[ "$applied" = "${PROBE_ADD},${PROBE_FIX}" ] \
  || _die "되돌린 뒤 이력에 V${PROBE_ADD}·V${PROBE_FIX} 가 순서대로 남아 있지 않다: '$applied'" 1

rm -rf "$WORK/after-fix"
"$SCRIPT_DIR/db-backup.sh" "$RESTORE_CONTAINER" "$WORK/after-fix" restore_1 >/dev/null
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/backup/manifest.json" "$WORK/after-fix/manifest.json" flywayHistory >/dev/null \
  || _die "forward-fix 뒤 스키마·데이터가 원래대로 돌아오지 않았다" 1
fix_top="$(_tgt_psql restore_1 'select version from flyway_schema_history order by installed_rank desc limit 1')" \
  || _die "forward-fix 뒤 이력 최상위 버전을 읽지 못했다" 1
_step "(i) forward-fix — 열 사라짐·이력에 V${PROBE_ADD}·V${PROBE_FIX} 남음(top ${fix_top})·이력 밖 측정 전부 일치"

# ---- 5. (ii) 데이터 손실 축 ---------------------------------------------------------
# M15/15A — V28 이 `operator_strategy.id`(싱글턴 키)를 DROP COLUMN 하고 그 표를 계정 소유로
# 옮겼다. 술어를 **계정으로** 바꾼다. 「가장 작은 계정」은 V28 의 이관 규칙과 같은 규칙이고,
# 이 job 의 DB 에는 스모크가 만든 계정 하나뿐이라 결정적이다 — 행이 둘이 되면 아래 비어 있음
# 검사가 아니라 이 술어가 먼저 어느 행인지 말한다.
Q_STRATEGY="select coalesce(candidate_limit::text, 'null') || '/' || revision::text from operator_strategy where account_id = (select min(id) from account)"
source_strategy="$(_src_psql "$Q_STRATEGY")"
[ -n "$source_strategy" ] \
  || _die "원본 operator_strategy 가 비어 있다 — 데이터 손실 축은 쓰기 왕복(S-23b) 뒤에 돌아야 한다" 1
case "$source_strategy" in
  null/*) _die "원본 candidate_limit 이 비어 있다 — 쓰기 왕복이 선행하지 않았다" 1 ;;
esac
[ "$(_tgt_psql restore_1 "$Q_STRATEGY")" = "$source_strategy" ] \
  || _die "복원본의 전략 값이 원본과 다르다" 1

_tgt_psql restore_1 "truncate operator_strategy, operator_strategy_revision" >/dev/null \
  || _die "복원본의 전략 두 표를 비우지 못했다" 1
[ -z "$(_tgt_psql restore_1 "$Q_STRATEGY")" ] || _die "TRUNCATE 뒤에도 전략 행이 남아 있다" 1
rm -rf "$WORK/after-loss"
"$SCRIPT_DIR/db-backup.sh" "$RESTORE_CONTAINER" "$WORK/after-loss" restore_1 >/dev/null
# 음성 대조는 **등식 불일치(1)** 만 통과한다. 앞 판은 비-0 을 전부 「붉음」으로 읽어, 비교가
# 아예 서지 않은 경우(도구 부재 2 · 대상 오류 3)까지 「잘 잡았다」로 지나쳤다 — 대조가 재는
# 것이 사라져도 알 수 없었다(PR #61 리뷰 B). stderr 는 가리지 않는다: 어긋남 줄이 보여야 한다.
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/backup/manifest.json" \
  "$WORK/after-loss/manifest.json" flywayHistory >/dev/null && loss_rc=0 || loss_rc=$?
case "$loss_rc" in
  1) ;;
  0) _die "데이터를 지웠는데 등식이 통과했다 — 판정이 아무것도 재지 않는다" 1 ;;
  *) _die "음성 대조가 등식 불일치(1)가 아니라 코드 ${loss_rc} 로 끝났다 — 비교가 서지 않았다" 1 ;;
esac
_step "(ii) 음성 대조 — 전략 두 표를 지우자 등식이 1 로 붉어진다"

"$SCRIPT_DIR/db-restore.sh" "$WORK/backup" "$RESTORE_CONTAINER" "$IMAGE" restore_2 "$RUN_ID"
[ "$(_tgt_psql restore_2 "$Q_STRATEGY")" = "$source_strategy" ] \
  || _die "다시 복원했는데 전략 값이 돌아오지 않았다" 1
_step "(ii) 양성 — 같은 백업으로 다시 복원하자 candidate_limit/revision 이 돌아왔다"

# ---- 6. 표 내용 지문의 꼴과 **계산** --------------------------------------------------
# M16/backup-hash. 위 등식 셋은 **양변을 같은 스크립트가** 재므로 지문의 계산법이 무엇이든
# 초록이다 — 계산이 옛 꼴(표 전체를 한 문자열로)로 돌아가도 이 job 의 작은 DB 에서는 아무
# 것도 붉어지지 않고, 그 상태로 운영에 가면 백업이 서지 않는다(2026-11-29 반입 정지).
#
# **꼴 이름끼리의 등식으로는 그것을 못 잡는다**(2026-11-30 실측: 계산을 옛 꼴로 돌리고 이름을
# 그대로 둔 변이에서 이 절이 초록이었다 · 묶음 키를 `ctid` 로 바꾼 변이도 초록이었고 그 상태에서
# 같은 내용 역순 두 표의 지문이 갈라졌다). 술어가 문자열에 걸려 있었기 때문이다.
#
# 그래서 이 절은 **골든 벡터**로 계산 자체를 묶는다: 고정 행들을 담은 탐침 표의 `contentDigest` 를
# **이 절이 셸 도구로 따로 접은 값**과 등식으로 맞춘다. 양변이 같은 스크립트가 아니므로, 계산의
# 어떤 변경도(옛 꼴 복귀 · 묶음 키 고정 · `ctid` 묶음 · 행 지문 상수 · 정렬·구분자 변경) 그 값을
# 바꿔 붉어진다. 꼴을 **정당하게** 올리는 변경은 아래 골든 유도와 기대 이름을 같은 커밋에서
# 바꾸게 되어 있다. 이 저장소의 「측정에 둘째 구현을 두지 않는다」를 여기서는 **일부러 깬다** —
# 둘째 구현이 바로 게이트이고, 그것이 「양변을 같은 스크립트가 잰다」를 깨는 유일한 길이다.
#
# 이 절이 재는 것 넷: ① 꼴 **이름** ② 꼴이 다를 때 비교가 **비교 불가(4)**로 갈라지고 그 가지에서도
# 행 수 축이 비어 있지 않은가 · **모르는 꼴**과 **선언만 옛 꼴**인 manifest 는 판정 불가(3)인가
# ③ 지문이 **한 칸 변이**에 응답하는가(행 수가 못 보는 축) ④ **계산이 이 꼴인가**(골든 등식, 변이
# 전·후 두 번). ④ 의 힘은 탐침의 **정의역**만큼이다 — 그래서 아래 선언이 NULL·빈 문자열·인용·개행·
# 넓은 행·별칭과 같은 이름의 열을 담는다.
EXPECTED_DIGEST_FORM='sha256-rows-hex2bucket/1'   # db-backup.sh 의 TABLE_CONTENT_DIGEST_FORM · db-restore.sh 의 아는 꼴 열거와 같아야 한다(의도된 중복 — 네 자리가 한 커밋에서 같이 움직여야 꼴을 바꿀 수 있다)
UNKNOWN_DIGEST_FORM='rehearsal-unknown-digest-form/0'   # 상류가 채택할 수 없는 이름이어야 한다 — 채택되면 이 음성 대조가 조용히 공허해진다

# 탐침 표의 **고정 행들**을 **칸 값으로** 선언한다. 행 텍스트는 아래 `_pg_record_text` 가
# PostgreSQL 의 레코드 출력 규칙에서 직접 내고, 골든은 그것을 접는다 — 서버에 묻지 않는다(물으면
# 다시 「같은 스크립트가 양변을」이 된다). 앞 판은 행 텍스트를 **짧은 ASCII 리터럴**로 적었고, 그래서
# 그 정의역 밖에서만 틀리는 계산 변이 다섯이 이 절을 초록으로 지났다(2026-11-30 리뷰 R2-M1 실측:
# `left(…,64)` · 인용 제거 · 개행→공백 · 끝 NULL→`''` · 수식 없는 `t::text` 로 되돌림).
#
# 그래서 담은 축: 짧은 ASCII · **NULL** 과 **빈 문자열**(레코드 출력에서 `(7,)` 대 `(8,"")` 로 갈린다) ·
# **큰따옴표**(인용과 겹쳐 적기) · **개행**(인용을 부르는 공백류) · **64 자를 넘는 넓은 행**(절단을
# 잡는다) · 그리고 텍스트 열 이름이 **`t`** 다(전행 참조 별칭과 같은 이름 — 수식 없는 `t::text` 로
# 돌아가면 지문이 그 열 하나의 해시로 줄어 골든과 어긋난다). 묶음 공유 한 쌍(`(1,a)`·`(36,v)`)과
# 중복 한 쌍(`(3,c)` 둘)은 그대로 둔다 — 묶음 안 정렬과 다중집합이 발화하는 자리다.
PROBE_NULL=$'\x01NULL\x01'                     # 빈 문자열과 구별되는 자리 표식(값으로 쓰지 않는 바이트)
PROBE_WIDE="$(printf 'wide-%.0s' {1..20})"     # 100 자 — 행 텍스트가 64 자를 넘는다
PROBE_IDS=(1    36  3   3   2   5   6   7              8   9      10        11)
PROBE_TS=('a'  'v' 'c' 'c' 'b' 'e' 'f' "$PROBE_NULL"  ''  'a"b'  $'a\nb'   "$PROBE_WIDE")
PROBE_MUTATE_ID=2                              # 한 칸 변이의 대상 — 그 id 를 가진 행이 하나여야 한다
PROBE_MUTATE_TO='B'

# PostgreSQL 의 레코드 출력 규칙(`record_out`)을 **규칙에서** 낸다: 칸이 비었거나 `"` `\` `,` `(` `)`
# 또는 공백류를 담으면 인용하고, 인용 안에서는 `"` 와 `\` 를 각각 **두 번 적는다**(역슬래시 탈출이
# 아니다). NULL 은 아무것도 적지 않는다. 이 구현이 서버와 **바이트 같다**는 것은 열두 가지 값
# (NULL·빈 문자열·인용·개행·탭·쉼표·역슬래시·괄호·앞뒤 공백·넓은 행)에서 실측했다 — 그 대조는
# 구현의 건전성 확인이고, 골든 값은 이 함수에서만 나온다.
_pg_record_text() { # <칸>… · NULL 은 $PROBE_NULL
  local out='(' first=1 f bs='\' dq='"'
  for f in "$@"; do
    [ "$first" = 1 ] || out="${out},"
    first=0
    [ "$f" = "$PROBE_NULL" ] && continue
    case "$f" in
      '' | *"$dq"* | *"$bs"* | *','* | *'('* | *')'* | *[[:space:]]*)
        f="${f//"$bs"/"$bs$bs"}"
        f="${f//"$dq"/"$dq$dq"}"
        out="${out}${dq}${f}${dq}" ;;
      *) out="${out}${f}" ;;
    esac
  done
  printf '%s)' "$out"
}

# 꼴의 정의를 **셸 도구로만** 접는다. ① 행 `::text` 를 sha256 hex ② hex 앞 두 자로 묶고 묶음 안을
# 바이트 순으로 정렬해 개행으로 이어 sha256 ③ `묶음 행수 묶음지문` 줄을 묶음 키 순으로 이어 sha256.
# 정렬은 `LC_ALL=C` 로 — SQL 쪽 `collate "C"` 와 같은 기준이다.
# `sha256sum` 의 출력에서 hex 만 떼는 것은 셸 확장으로 한다 — 이 파일에 새 외부 도구를 들이지 않는다.
_sha256_hex() { local out; out="$(printf '%s' "$1" | sha256sum)"; printf '%s' "${out%% *}"; }

_golden_table_digest() { # <행 ::text>…
  local r h key n prev outer=""
  declare -A buckets=()
  for r in "$@"; do
    h="$(_sha256_hex "$r")"
    key="${h:0:2}"
    prev="${buckets[$key]-}"
    buckets[$key]="${prev:+$prev$'\n'}$h"
  done
  while IFS= read -r key; do
    n="$(printf '%s\n' "${buckets[$key]}" | wc -l)"
    outer="${outer:+$outer$'\n'}${key} ${n} $(_sha256_hex "$(printf '%s\n' "${buckets[$key]}" | LC_ALL=C sort)")"
  done < <(printf '%s\n' "${!buckets[@]}" | LC_ALL=C sort)
  _sha256_hex "$outer"
}

# 선언된 칸 값으로 탐침 표의 골든을 낸다. `--mutated` 면 한 칸 변이 뒤의 상태다 — **선언이 하나**이고
# 변이 전·후가 거기서 유도되므로, 두 배열을 손으로 맞춰 두던 자리가 없다.
_golden_probe_digest() { # [--mutated]
  local -a ts=("${PROBE_TS[@]}") texts=()
  local i hits=0
  if [ "${1:-}" = '--mutated' ]; then
    for i in "${!PROBE_IDS[@]}"; do
      if [ "${PROBE_IDS[$i]}" = "$PROBE_MUTATE_ID" ]; then
        ts[$i]="$PROBE_MUTATE_TO"
        hits=$((hits + 1))
      fi
    done
    [ "$hits" -eq 1 ] || return 1
  fi
  for i in "${!PROBE_IDS[@]}"; do
    texts+=("$(_pg_record_text "${PROBE_IDS[$i]}" "${ts[$i]}")")
  done
  _golden_table_digest "${texts[@]}"
}
digest_form="$(jq -r 'if (.digestForms | type) == "object" then (.digestForms.tableContent // "없음") else "없음" end' \
  "$WORK/backup/manifest.json")" || _die "백업 manifest 에서 지문 꼴을 읽지 못했다" 1
[ "$digest_form" = "$EXPECTED_DIGEST_FORM" ] \
  || _die "백업 manifest 의 표 내용 지문 꼴이 '$digest_form' 이다 — '$EXPECTED_DIGEST_FORM' 이어야 한다. 지문 계산이 바뀌었으면 db-backup.sh 와 이 줄을 같이 올린다" 1
[ "$(jq -r '.measurements.tables | length' "$WORK/backup/manifest.json")" -gt 0 ] \
  || _die "백업 manifest 에 표가 하나도 없다 — 아래 꼴 대조가 공허하다" 1

# ② 옛 꼴 manifest 를 **만들어** 건다 — 운영에 보존된 백업들이 이 모양이다. 표별 칸을
#    **열거**로 짓는다(개명이 아니다): 더하기식 개명은 새 manifest 의 칸을 전부 물려받아
#    가짜 옛 꼴과 새 꼴이 `rows` 밖에서 **언제나 일치**하고, 그러면 `_tables_json` 의 마지막
#    투영(`{rows, contentDigest}`)이 미래에 빠져 **진짜** 옛 백업의 복원이 「한쪽에만 있는 칸」으로
#    어긋남(1)이 되는 회귀를 이 절이 못 본다(2026-11-30 리뷰 A-M1). 열거면 표별 칸이 하나라도
#    늘어난 순간 양변이 `{rows}` 대 `{rows, 새 칸}` 으로 갈라져 아래 `_die` 가 발화한다.
#    그리고 같은 옛 꼴에 **행 수 한 칸만** 틀어 둔 판을 하나 더 건다: 비교 불가 가지가 행 수를
#    여전히 재는지(1 이 나오는지)를 본다. 더하기만 한 대조가 아니라 **바꿔치운** 대조여야 그
#    가지가 공허하지 않음이 측정된다.
jq '.measurements.tables |= map_values(
      if type == "object" then {rows: .rows, contentSha256: .contentDigest} else . end)
    | del(.digestForms)' "$WORK/backup/manifest.json" > "$WORK/legacy-manifest.json" \
  || _die "옛 꼴 manifest 를 만들지 못했다" 1
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/legacy-manifest.json" "$WORK/backup/manifest.json" \
  >/dev/null && form_rc=0 || form_rc=$?
[ "$form_rc" -eq 4 ] \
  || _die "옛 꼴 manifest 대조가 비교 불가(4)가 아니라 코드 ${form_rc} 로 끝났다 — 꼴이 다른 양변을 등식으로 재거나 조용히 건너뛰고 있다" 1

jq '(.measurements.tables | keys[0]) as $k
    | .measurements.tables[$k].rows = ((.measurements.tables[$k].rows | tonumber) + 1 | tostring)' \
  "$WORK/legacy-manifest.json" > "$WORK/legacy-rowbump.json" \
  || _die "옛 꼴 + 행 수 변조 manifest 를 만들지 못했다" 1
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/legacy-rowbump.json" "$WORK/backup/manifest.json" \
  >/dev/null 2>&1 && bump_rc=0 || bump_rc=$?
[ "$bump_rc" -eq 1 ] \
  || _die "옛 꼴에서 행 수를 틀었는데 어긋남(1)이 아니라 코드 ${bump_rc} 로 끝났다 — 비교 불가 가지가 행 수를 재지 않는다" 1

#    모르는 꼴은 **접지 않고 선다**(판정 불가 3). 비교 불가로 접으면 꼴이 올라간 뒤 옛 checkout 으로
#    복원할 때 전 복원이 0 으로 끝나고, manifest 의 그 한 칸을 바꾸는 것만으로 내용 축이 꺼진다.
jq --arg f "$UNKNOWN_DIGEST_FORM" '.digestForms.tableContent = $f' \
  "$WORK/backup/manifest.json" > "$WORK/unknown-form-manifest.json" \
  || _die "모르는 꼴 manifest 를 만들지 못했다" 1
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/unknown-form-manifest.json" "$WORK/backup/manifest.json" \
  >/dev/null 2>&1 && unknown_rc=0 || unknown_rc=$?
[ "$unknown_rc" -eq 3 ] \
  || _die "모르는 꼴('${UNKNOWN_DIGEST_FORM}')을 걸었는데 판정 불가(3)가 아니라 코드 ${unknown_rc} 로 끝났다 — 아는 꼴 열거가 비었거나 모르는 이름을 비교 불가로 접고 있다" 1

#    **선언만 옛 꼴**인 manifest 도 판정 불가(3)다 — 꼴 칸만 지우고 표별 칸은 새 이름으로 둔 것이
#    그것이다(어떤 백업도 이 모양을 만들지 않는다). 위 ②의 옛 꼴 판은 표별 칸까지 옛 이름으로
#    **열거해** 짓는다 — 그 둘의 차이가 4 와 3 을 가른다(2026-11-30 리뷰 R2-L1).
jq 'del(.digestForms)' "$WORK/backup/manifest.json" > "$WORK/incoherent-manifest.json" \
  || _die "선언만 옛 꼴인 manifest 를 만들지 못했다" 1
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/incoherent-manifest.json" "$WORK/backup/manifest.json" \
  >/dev/null 2>&1 && incoherent_rc=0 || incoherent_rc=$?
[ "$incoherent_rc" -eq 3 ] \
  || _die "꼴 칸만 지운 manifest(표별 칸은 새 이름)가 판정 불가(3)가 아니라 코드 ${incoherent_rc} 로 끝났다 — 선언만으로 옛 꼴을 주장해 내용 축을 끄는 길이 열려 있다" 1
_step "지문 꼴 '${digest_form}' · 옛 꼴 대조 비교 불가(4) · 그 가지에서 행 수 변조는 어긋남(1) · 모르는 꼴과 선언만 옛 꼴은 판정 불가(3)"

# ③④ **한 칸 변이와 골든 등식.** 표를 이 리허설이 만들어 쓴다 — 앱 표의 제약·트리거에 기대지
#    않고, 행 수가 같은 채 한 칸만 달라진 두 측정을 만든다(위 (ii) 의 TRUNCATE 대조는 행 수도 함께
#    바뀌므로 지문 축을 홀로 재지 못한다). 쓰기는 **이 실행이 만든 컨테이너 안에서만** 일어난다.
#    **삽입 순서를 일부러 섞는다** — id 순도 지문 순도 아닌 물리 배치에서 같은 값이 나와야 한다.
#    PK 를 두지 않는 것은 같은 행을 두 번 담기 위해서다(다중집합 축).
[ "${#PROBE_IDS[@]}" -eq "${#PROBE_TS[@]}" ] \
  || _die "탐침 선언의 두 배열 길이가 다르다(${#PROBE_IDS[@]} 대 ${#PROBE_TS[@]})" 1
# 텍스트 열 이름이 `t` 이고 NULL 을 받는다. INSERT 는 **섞어 넣는다** — id 순도 지문 순도 아닌 물리
# 배치에서 같은 값이 나와야 한다. 따옴표가 든 값이 있어 SQL 은 인용하지 않는 heredoc 으로 적는다.
_tgt_psql restore_2 "create table rehearsal_digest_probe (id int not null, t text)" >/dev/null \
  || _die "지문 대조용 표를 만들지 못했다" 1
PROBE_INSERT="$(cat <<'SQL'
insert into rehearsal_digest_probe (id, t) values
  (9, 'a"b'), (7, null), (3, 'c'), (11, repeat('wide-', 20)), (1, 'a'), (10, E'a\nb'),
  (36, 'v'), (8, ''), (3, 'c'), (5, 'e'), (2, 'b'), (6, 'f')
SQL
)"
_tgt_psql restore_2 "$PROBE_INSERT" >/dev/null \
  || _die "지문 대조용 행을 넣지 못했다" 1
rm -rf "$WORK/probe-before" "$WORK/probe-after"
"$SCRIPT_DIR/db-backup.sh" "$RESTORE_CONTAINER" "$WORK/probe-before" restore_2 >/dev/null
[ "$(_tgt_psql restore_2 "update rehearsal_digest_probe set t = '${PROBE_MUTATE_TO}' where id = ${PROBE_MUTATE_ID} returning 1")" = "1" ] \
  || _die "지문 대조용 한 칸을 바꾸지 못했다(바뀐 행이 하나가 아니다)" 1
"$SCRIPT_DIR/db-backup.sh" "$RESTORE_CONTAINER" "$WORK/probe-after" restore_2 >/dev/null

probe_rows_before="$(jq -r '.measurements.tables.rehearsal_digest_probe.rows' "$WORK/probe-before/manifest.json")"
probe_rows_after="$(jq -r '.measurements.tables.rehearsal_digest_probe.rows' "$WORK/probe-after/manifest.json")"
[ "$probe_rows_before" = "$probe_rows_after" ] \
  || _die "한 칸 변이가 행 수를 바꿨다(${probe_rows_before} → ${probe_rows_after}) — 이 대조는 지문 축을 홀로 재지 않는다" 1
# 위 배열이 실제로 넣은 행들과 어긋나면 아래 골든 등식이 잡지만, 어느 쪽이 틀렸는지는 행 수가 먼저 말한다.
[ "$probe_rows_before" = "${#PROBE_IDS[@]}" ] \
  || _die "탐침 표의 행 수(${probe_rows_before})가 선언(${#PROBE_IDS[@]})과 다르다 — 배열과 INSERT 가 갈라졌다" 1

# ④ **골든 등식** — 여기서 계산이 묶인다. 양변 가운데 하나는 SQL 이 아니다.
probe_digest_before="$(jq -r '.measurements.tables.rehearsal_digest_probe.contentDigest' "$WORK/probe-before/manifest.json")"
probe_digest_after="$(jq -r '.measurements.tables.rehearsal_digest_probe.contentDigest' "$WORK/probe-after/manifest.json")"
golden_before="$(_golden_probe_digest)" || _die "골든 값을 계산하지 못했다" 1
golden_after="$(_golden_probe_digest --mutated)" \
  || _die "변이 뒤 골든 값을 계산하지 못했다 — 변이 대상 id(${PROBE_MUTATE_ID})를 가진 행이 하나가 아니다" 1
[ "$golden_before" != "$golden_after" ] \
  || _die "두 골든 값이 같다 — 유도가 입력을 보지 않는다(이 등식은 공허하다)" 1
[ "$probe_digest_before" = "$golden_before" ] \
  || _die "탐침 표의 지문이 골든 값과 다르다(지문 ${probe_digest_before} · 골든 ${golden_before}) — 지문 **계산**이 '${EXPECTED_DIGEST_FORM}' 의 정의와 어긋난다. 꼴을 일부러 바꿨다면 db-backup.sh 의 상수·db-restore.sh 의 아는 꼴 열거·이 절의 기대 이름과 골든 유도(_pg_record_text·_golden_table_digest)를 같은 커밋에서 올린다" 1
[ "$probe_digest_after" = "$golden_after" ] \
  || _die "한 칸 바꾼 탐침 표의 지문이 골든 값과 다르다(지문 ${probe_digest_after} · 골든 ${golden_after}) — 지문 계산이 '${EXPECTED_DIGEST_FORM}' 의 정의와 어긋난다" 1
_step "골든 등식 — 고정 ${probe_rows_before}행(섞어 넣음 · 묶음 공유 한 쌍 · 중복 한 쌍)의 지문이 셸로 따로 접은 값과 같다(변이 전·후 두 번)"
"$SCRIPT_DIR/db-restore.sh" --compare "$WORK/probe-before/manifest.json" \
  "$WORK/probe-after/manifest.json" >/dev/null 2>"$WORK/probe-compare.err" && probe_rc=0 || probe_rc=$?
[ "$probe_rc" -eq 1 ] \
  || _die "한 칸만 바꿨는데 등식이 어긋남(1)이 아니라 코드 ${probe_rc} 로 끝났다 — 내용 지문이 아무것도 재지 않는다" 1
# 어긋난 **칸의 이름**까지 본다 — 코드 1 만으로는 어느 축이 잡았는지 모른다. `grep` 을 쓰지
# 않는다(이 호스트의 셸 `grep` 은 래퍼다 — M15/7C④ 실측).
case "$(cat "$WORK/probe-compare.err")" in
  *contentDigest*) ;;
  *) _die "한 칸 변이의 어긋남이 contentDigest 를 지목하지 않는다: $(cat "$WORK/probe-compare.err")" 1 ;;
esac
_step "한 칸 변이 — 행 수 ${probe_rows_before} 그대로인데 contentDigest 가 어긋난다(1)"

echo "== 리허설 통과 — 복원 등식 10가지 · forward-fix · 데이터 손실 왕복 · 지문의 꼴·계산(골든)과 그 비공허 =="

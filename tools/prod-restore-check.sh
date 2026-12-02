#!/usr/bin/env bash
# M17/17J D-6 — 백업 한 벌이 **성한지**(실제로 복원되고 원본과 등식인지) 운영 무접촉으로 본다.
# runbook §8.1 의 절차이고, 그 절은 이제 이 스크립트 호출 한 줄만 싣는다.
#
#     ./tools/prod-restore-check.sh --backup-dir <한 벌의 디렉터리> [--project <이름>]
#
# **왜 스크립트인가.** 이 절차는 산문 안의 일곱 줄로 네 라운드를 돌았고 매 라운드 셸 의미론에서 **새
# 구멍 하나**를 냈다(`ps -q` 가 멈춘 컨테이너를 숨긴다 · 텍스트 추출이 주석의 옛 핀을 집는다 · 대화형
# 셸에서 `${X:?}` 가 그 줄만 실패하고 다음 줄이 **빈 이미지로** 돈다). 산문 안에서는 가드가 잡는 것이
# **줄 문자열의 등식**뿐이고 거동이 아니다. 여기로 옮기면 네 갈래와 치움이 `tools/prod-guards-check.sh`
# 의 가짜 `docker` 앞에서 **실행으로** 잠긴다(17G verifier r4 의 참고 의견 · 팀장 채택).
#
# **쓰기 0 인 자리**: 운영 컨테이너 · 운영 볼륨 · 운영 DB · 보관 디렉터리. 이 스크립트가 만드는 것은
# 사본 컨테이너 하나와 그 익명 볼륨이고 끝에 **자기 라벨로** 지운다(trap — 실패 경로에서도 돈다).
# 사본은 `--network none` 이고 host 포트를 publish 하지 않는다(`tools/db-restore.sh` 가 그렇게 띄운다).
#
# **고정이고 인자가 아닌 것**(표면을 늘리지 않는다): 사본 컨테이너 이름 · 복원 DB 이름 · 라벨 키 ·
# 라벨 값 · 여유 공간 하한의 배수. 그 하한을 넘겨야 하는 자리에서는 `tools/db-restore.sh` 를 직접 부르는
# 길이 이미 있다.
#
# 종료 코드 — `db-restore.sh` 의 것(1·2·3·4)을 **옮긴다**. `4`(비교 불가)만 **같은 뜻으로 남긴다** —
# 그 값은 이 저장소에서 「표 내용 지문의 꼴이 양변에서 다르다」의 이름이고, 자리를 옮기면 그 관례가 깨진다.
#
#   0  **측정 전부 일치** — 그 백업은 성하다
#   2  **미뤘다** — 복원 점검·보관 정리 잠금 경합(다른 run 이 돈다). 기다린 뒤 다시
#   3  **전제 실패** — 인자 · 백업 디렉터리 · 여유 공간 · **이미지 참조를 얻지 못했다**(§8.1 의 D 갈래) ·
#      잠금 자리의 소유·권한 · 앞 시도의 사본을 치우지 못했다
#   4  **비교 불가** — 복원은 성공했고 표 내용 지문만 옛 꼴이라 그 축을 재지 않았다(행 수와 나머지는 등식).
#      `db-restore.sh` 가 그 값을 내면 **그대로 통과시킨다**(아래 `_rc_translate` 의 `4` 가지)
#   5  `db-restore.sh` 의 `1` — 복원 실패 또는 등식 어긋남
#   6  `db-restore.sh` 의 `2` — 도구 부재
#   7  `db-restore.sh` 의 `3` — 대상 오류
#   8  **모르는 코드** — `db-restore.sh` 의 넷 밖
#   9  **사본 이름을 리허설 라벨 없는 컨테이너가 쥐고 있다** — 손대지 않았다
#  10  복원은 끝났는데 **판정 문면을 읽지 못했다** — 끝 줄이 아는 둘 중 어느 것도 아니다
#  11  사본 이름의 리허설 컨테이너가 **지금 돌고 있다** — 지우지 않았다(다른 run 이 쓰는 중이다)
#
# **`1` 은 이 래퍼가 내지 않는 값이다** — 나오면 셸이 `set -e`·`pipefail` 로 죽은 것이고, 그때
# 종료 코드는 그 자리에서 실패한 도구의 것이다(백업 래퍼의 머리말과 같은 진술 · cr r2 L-7).
#
# **`2` 가 미룸이다 — 다른 래퍼의 `4` 와 다르다.** 이 가족에서 `4` 는 「비교 불가」의 이름이고 그 뜻은
# `db-restore.sh --compare` 와 **같아야** 하므로 자리를 옮길 수 없다. 그래서 미룸이 빈 수 `2` 를 쓴다
# (`db-restore.sh` 의 `2`(도구 부재)는 `6` 으로 번역되므로 겹치지 않는다). runbook §8.1 의 표가 정본이다.
#
# **종료 코드로 「전부 일치」와 「비교 불가」가 갈리지 않는다** — `db-restore.sh` 는 복원 경로에서 둘 다
# `0` 으로 끝내고 사실은 끝 줄에만 있다(그 선택의 사유는 그 파일에 적혀 있다: 적법한 옛 백업의 복원이
# 「실패」로 읽히는 자리가 되돌림이 급한 순간이다). 그래서 이 래퍼가 **끝 줄을 읽어** 그 둘을 코드로
# 가른다 — 주기로 거는 쪽(17K)이 문면을 파싱하지 않아도 되게.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "restore-check: $1" >&2; exit "${2:-3}"; }
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# 고정 자원 이름 — 인자가 아니다(표면을 늘리지 않는다).
RC_CONTAINER=bv-restore-check
RC_DATABASE=restore_check
RC_LABEL_KEY=bidvector.rehearsal
# **복원본은 덤프의 여러 배다.** 17G 실측: `db.dump` 404,636,269 바이트가 복원본 DB 2,656 MB 였다(약
# 6.6 배). §8.1 이 요구하는 것은 그 **두 배 여유**이므로 배수를 14 로 둔다(6.6 × 2 에 여유). 이 값을
# 넘겨야 하는 자리에서는 `db-restore.sh` 를 직접 부른다.
RC_SIZE_FACTOR=14
# **잠금의 이름 — 이름 공간을 compose 가 쓸 수 없는 글자로 가른다**(verifier r2 low 10).
# `.excl` 의 **점**이 그 가름이다: compose 프로젝트 이름은 소문자·숫자·`-`·`_` 만 받으므로(그 도구의
# 규약) **어떤 적법한 프로젝트 이름도** `_prod_project_lock <프로젝트>` 로 이 파일을 만들 수 없다.
# 앞 판은 `restore-check` 였고, `--project restore-check` 로 부른 백업 run 은 프로젝트 잠금이 **같은
# 파일**이 되어 정리가 **언제나** 건너뛰었다(실측). 적법하지 않은 `--project` 값이 들어오는 창은
# `tools/prod-backup.sh` 의 **유도 경로 등식**이 따로 받는다(겹 둘).
#
# `_prod_project_lock <이름>` 은 `<잠금 자리>/prod.<이름>.lock` 을 잡으므로(그 술어의
# 정의) 이 값이 만드는 파일은 `prod.restore-check.lock` 이다. `tools/prod-backup.sh` 가 **같은 파일**을
# `-n` 으로 시험한다 — 그쪽은 완성된 파일 이름을 상수로 들고 있고, `tools/prod-env.sh` 는 이 slice 에서
# 무접촉이라 상수를 그쪽으로 뽑지 않았다. 그래서 **두 리터럴이 같은 파일을 가리키는지를 가드가 잰다**.
RC_LOCK_PROJ=restore-check.excl

BUNDLE="" PROJECT=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --backup-dir) _need "$@"; BUNDLE="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
[ -n "$BUNDLE" ] || _die "사용법: $0 --backup-dir <한 벌의 디렉터리> [--project <이름>]" 3
for _t in docker jq df; do
  command -v "$_t" >/dev/null 2>&1 || _die "${_t} 가 필요하다" 3
done
unset _t
[ -d "$BUNDLE" ] || _die "백업 디렉터리가 없거나 디렉터리가 아니다: ${BUNDLE}" 3

# ── 잠금 하나 — 복원 점검끼리, 그리고 보관 정리와 **서로 배제한다** ─────────────
# 고른 쪽과 사유(code-review r1 H-1 · M-1 · verifier r1 M-4 의 뿌리):
#
# **프로젝트 잠금을 쓰지 않는다.** 이 스크립트는 운영 스택에 아무것도 쓰지 않는데, 2~4 분 동안 그
# 잠금을 쥐면 아침 사슬과 **백업 타이머가 미뤄진다** — 그리고 백업의 미룸은 이 slice 의 설계대로
# **운다**(§8.7). 장애 때 백업 한 벌을 점검하는 운영자가 「백업이 없는 날」 경보를 만드는 교환은 나쁘다.
#
# **전용 잠금 하나를 쓴다.** `_prod_project_lock` 에 프로젝트 이름이 아니라 **이 이름**을 준다 — 그
# 술어가 잠금 자리의 소유자·권한까지 보므로(`/run/lock` 은 sticky·world-writable 이다) 그 경화를
# 그대로 물려받는다. 그 잠금이 닫는 것 둘:
#   ⓐ **복원 점검끼리**(cr H-1) — 둘이 겹쳐 뒤에 온 run 이 앞 run 의 **복원 중인** 사본을 지우고,
#      앞 run 이 성한 백업에 「복원 실패」라는 **거짓 음성**을 내는 길.
#   ⓑ **보관 정리와**(cr M-1) — 읽는 중인 벌을 타이머 run 의 정리나 `--prune-only` 가 `rm -rf` 하는 길.
#      `tools/prod-backup.sh` 의 `_bk_prune` 가 **같은 잠금**을 `-n` 으로 잡고, 못 잡으면 **정리만
#      건너뛴다**(백업 자체는 끝낸다 — 그쪽이 주목적이다).
# 먼저 잡은 쪽이 이기고 뒤에 온 쪽이 양보하므로 창이 남지 않는다.
_prod_project_lock "$RC_LOCK_PROJ" \
  || { [ -n "${_PROD_LOCK_BUSY:-}" ] \
         && _die "다른 복원 점검이나 보관 정리가 돌고 있다 — **미뤘다**. 그 run 이 끝난 뒤 다시(이 잠금이 읽는 중인 벌을 정리가 지우는 길과 사본이 겹치는 길을 함께 닫는다)" 2 \
         || _die "$_PROD_LOCK_ERR" 3; }
for _a in roles.sql db.dump manifest.json; do
  [ -r "${BUNDLE}/${_a}" ] || _die "백업에 ${_a} 가 없다: ${BUNDLE}" 3
done
unset _a
# 바이트 대조(manifest 가 적은 해시 ↔ 실제 파일)는 **`db-restore.sh` 가 한다** — 두 번째 구현을 두지 않는다.

# ── 여유 공간 — 복원본이 들어갈 자리는 **docker 의 데이터 root** 다 ────────────
# 백업 디렉터리의 파일 시스템이 아니다(§8.1 이 `df /var/lib/docker` 를 보는 사유). 그 자리를 **docker 에게
# 직접 묻는다** — 경로를 지어내면 데이터 root 를 옮긴 host 에서 조용히 다른 파일 시스템을 잰다.
DOCKER_ROOT="$(docker info -f '{{.DockerRootDir}}' 2>/dev/null || true)"
[ -n "$DOCKER_ROOT" ] \
  || _die "docker 의 데이터 root 를 읽지 못했다(docker info) — 복원본이 들어갈 여유를 판정할 수 없다. docker 가 도는지 먼저 본다" 3
dump_bytes="$(stat -c '%s' "${BUNDLE}/db.dump" 2>/dev/null || true)"
[[ "$dump_bytes" =~ ^[0-9]+$ ]] || _die "덤프 크기를 읽지 못했다: ${BUNDLE}/db.dump" 3
# MB 로 올림한 뒤 배수. `0` 바이트 덤프에서도 하한이 0 이 되지 않게 1 MB 를 바닥으로 둔다.
dump_mb=$(( (dump_bytes + 1048575) / 1048576 ))
[ "$dump_mb" -ge 1 ] || dump_mb=1
need_mb=$(( dump_mb * RC_SIZE_FACTOR ))
avail_mb="$(df -Pm -- "$DOCKER_ROOT" 2>/dev/null | awk 'NR == 2 { print $4 }' || true)"
[[ "$avail_mb" =~ ^[0-9]+$ ]] \
  || _die "docker 데이터 root 의 여유 공간을 읽지 못했다(${DOCKER_ROOT}) — 판정 불가" 3
[ "$avail_mb" -ge "$need_mb" ] \
  || _die "복원본이 들어갈 여유가 없다(${DOCKER_ROOT} 여유 ${avail_mb} MB < 필요 ${need_mb} MB = 덤프 ${dump_mb} MB × ${RC_SIZE_FACTOR}) — 시작하지 않는다. 복원본은 덤프의 여러 배이고 그 두 배 여유를 본다" 3

# ── 사본 격리 — 그 이름을 **남의 컨테이너**가 쥐고 있으면 손대지 않는다 ────────
# `--type container` 는 같은 이름의 **이미지·볼륨·네트워크**가 이 조회에 끼어들지 않게 한다
# (`db-restore.sh` 가 같은 조회에 그 겹을 두고 사유를 적어 둔 그대로다).
#
# **지우는 조건은 리허설 라벨의 존재**다 — 운영 컨테이너는 그 라벨 키를 갖지 않는다. 보여 주기만 하고
# 무조건 지우면 같은 이름의 남의 컨테이너를 지우는 길이 열린다. 사람 눈이 아니라 술어로 닫는다.
#
# **라벨 값이 아니라 존재**로 가른다. 앞 시도의 표식은 이 run 의 것과 다르므로(표식에 시각이 든다)
# 값 등식으로 보면 **앞 시도의 잔존을 영원히 치울 수 없고**, 그 자리는 장애 한가운데의 막다른 길이다
# (§8.1 이 그 사고를 적는다). 값이 아니라 「리허설 라벨이 붙어 있는가」가 조건이다.
# **라벨이 있어도 「지금 도는」 것은 지우지 않는다**(code-review r1 H-1). 앞 판은 라벨의 존재만 보고
# 곧바로 `rm -f` 를 쳤다 — 위 잠금이 복원 점검끼리의 겹침을 닫지만, 잠금을 거치지 않은 실행(손으로
# 띄운 사본 · SIGKILL 로 죽어 잠금만 풀린 run 의 살아 있는 컨테이너)이 남는다. 그 컨테이너를 지우면
# 그 쪽의 `db-restore.sh` 가 사라진 컨테이너에 `docker exec` 를 치다 죽고, 그 래퍼가 그것을 `5`
# (「복원 실패 … 그 백업으로 되살리지 않는다」)로 번역한다 — **성한 백업에 대한 거짓 음성**이고,
# 그 거짓이 비싼 자리가 되돌림이 급한 순간이라는 것은 아래 이미지 핀 절이 스스로 적은 전제다.
# 「잔존」과 「지금 도는 남의 것」을 가르는 축이 `.State.Running` 이다.
# **존재와 라벨을 가른다**(code-review r2 L-2). 라벨 템플릿은 `.Config.Labels` 가 `null` 인
# 컨테이너에서 **터진다**(`db-restore.sh` 가 같은 자리에 그 사실을 적는다). 앞 판은 그 터짐을
# 「그 이름이 비었다」로 읽고 지나갔다 — 파괴는 없지만(뒤의 `db-restore.sh` 가 라벨 등식으로 거절)
# 운영자가 받는 문면이 「대상 오류」이고 진짜 사실(「그 이름을 남이 쥐었다」 = `9`)을 가리키지 않았다.
# 그래서 먼저 **존재**를 묻고, 있는데 라벨을 못 읽으면 `9` 로 보낸다.
stale_rc=0
docker inspect --type container "$RC_CONTAINER" >/dev/null 2>&1 || stale_rc=$?
if [ "$stale_rc" -eq 0 ]; then
  stale_label="$(docker inspect --type container \
    -f "{{json .Config.Labels}}" "$RC_CONTAINER" 2>/dev/null \
    | jq -r --arg k "$RC_LABEL_KEY" 'if type == "object" then (.[$k] // "") else "" end' 2>/dev/null)" \
    || _die "사본 이름 ${RC_CONTAINER} 를 쥔 컨테이너가 **있는데 그 라벨을 읽지 못했다** — 남의 것일 수 있으므로 손대지 않았다. 'docker inspect ${RC_CONTAINER}' 로 무엇인지 확인한 뒤 결정한다" 9
  if [ -n "$stale_label" ]; then
    stale_running="$(docker inspect --type container -f '{{.State.Running}}' "$RC_CONTAINER" 2>/dev/null || true)"
    [ "$stale_running" != true ] \
      || _die "사본 이름 ${RC_CONTAINER} 의 리허설 컨테이너가 **지금 돌고 있다**(라벨 ${stale_label}) — 다른 run 이 쓰는 중이다. **지우지 않았다**. 그 run 이 끝난 뒤 다시(지우면 그쪽이 성한 백업에 「복원 실패」라는 거짓 판정을 낸다)" 11
    echo "restore-check: 앞 시도의 **멈춘** 사본이 남아 있다(${RC_CONTAINER} · 리허설 라벨 ${stale_label}) — 치우고 이어 간다"
    # **치우는 사이에 스스로 사라지는 정상 경쟁이 있다**(code-review r2 L-3): 운영자가 멈춘
    # 컨테이너를 치우거나 다른 run 의 trap 이 라벨로 치운다(이 파일이 그 trap 을 스스로 둔다).
    # 그때 비-0 을 그대로 선 꼴로 내면 **이미 치워진 것을 치우라는** 문면이 된다. 실패 뒤에 존재를
    # 다시 묻고 **있을 때만** 선다.
    docker rm -f -v "$RC_CONTAINER" >/dev/null 2>&1 \
      || { docker inspect --type container "$RC_CONTAINER" >/dev/null 2>&1 \
           && _die "앞 시도의 사본을 치우지 못했고 **아직 있다**(${RC_CONTAINER}) — 'docker rm -f -v ${RC_CONTAINER}' 를 직접 치고 다시" 3; }
  else
    _die "사본 이름 ${RC_CONTAINER} 를 **리허설 라벨이 없는** 컨테이너가 쥐고 있다 — 남의 것이다. 손대지 않았다. 'docker ps -a --filter name=^${RC_CONTAINER}\$' 로 무엇인지 확인한 뒤 결정한다(운영 컨테이너는 이 라벨 키를 갖지 않는다)" 9
  fi
fi

# ── 이미지 참조 — 네 갈래 ──────────────────────────────────────────────────────
# 운영과 **같은 참조**를 준다. 떠 있는 태그로 복원하면 다른 빌드로 떠 세션 설정이 갈리고 지문이
# **거짓으로** 어긋날 수 있다(`OPEN-M16-BACKUP-DIGEST-SESSION-SETTINGS` — 그때 처방이 「복원본을 쓰지
# 않는다」이므로 되돌림이 급한 순간의 거짓 경보다). 그래서 digest 핀만 받는다.
#
#   A 운영 postgres 가 **도는 중** → 그 컨테이너의 `.Config.Image`
#   B **멈춤** → 같은 자리. `ps -q` 는 도는 것만 내므로 **`-aq`** 로 묻는다(이 절을 펼 개연이 가장 큰
#     순간이 B 다. 빈 값으로 복원을 돌리면 「대상 컨테이너를 만들지 못했다」라는 **원인을 가리키지 않는
#     문면**으로 끝난다 — 17G 실측)
#   C **컨테이너가 아예 없다** → 반입 트리 compose 의 digest 핀. **구조로 읽는다**(`config
#     --no-interpolate --format json`) — `grep` 으로 긁으면 주석 줄의 옛 핀이나 다른 서비스의 postgres
#     digest 를 조용히 집는다(17G 변이 표)
#   D **둘 다 없다** → **복원을 시작하지 않는다.** 산문에서는 `&&` 이음이 그 단락을 만들었고, 여기서는
#     구조가 만든다(이 분기 뒤에 복원 줄이 없다)
#
# `--no-interpolate` 때문에 compose 의 `${VAR:-…}` 는 **문자 그대로** 건너온다 — 그 글자가 든 값은
# `docker run` 에서 참조 오류로 끝나고 문면이 원인을 가리키지 않는다(17G L-1). 그래서 거절해 D 로 보낸다.
# **digest 는 64 자 hex 전부여야 한다**(cr r1 L-5). 앞 판의 `*@sha256:?*` 는 **한 글자**만 있어도
# 통과했고, 잘린 digest 는 `db-restore.sh` 의 `docker run` 에서 「대상 컨테이너를 만들지 못했다」
# (그 스크립트의 1 → 이 래퍼의 5)로 끝났다 — **원인을 가리키지 않는 문면**이고, 보간 꼴을 D 로 보낸
# 사유와 같은 부류다.
_rc_pin_ok() { # <참조> → digest 핀이고 보간 꼴이 아니면 0
  case "${1:-}" in
    *'${'*) return 1 ;;
  esac
  [[ "${1:-}" =~ @sha256:[0-9a-f]{64}$ ]]
}
# **compose 파일 셋을 주지 않는다 — `-p` 하나로 묻는다.** 이 스크립트는 운영 env 파일을 인자로 받지
# 않으므로(장애 때 쓰는 읽기 도구다) 덧쓰기 셋을 함께 주면 compose 가 `${VAR:?}` 보간에서 멈춘다
# (실측: `-f` 셋 + `-p` 는 「required variable … is missing a value」로 rc 1 · `-p` 하나는 rc 0).
# `-p` 는 데몬의 프로젝트 라벨로 찾으므로 compose 파일이 필요 없다 — §8.1 의 문면이 그 꼴이었다.
RC_PROJECT="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
IMAGE="" IMAGE_SRC=""
pgc_raw="$(docker compose -p "$RC_PROJECT" ps -aq postgres 2>/dev/null || true)"
PGC="$(printf '%s\n' "$pgc_raw" | sed -n '1p')"
if [ -n "$PGC" ]; then
  cand="$(docker inspect --type container -f '{{.Config.Image}}' "$PGC" 2>/dev/null || true)"
  if _rc_pin_ok "$cand"; then IMAGE="$cand"; IMAGE_SRC="운영 postgres 컨테이너"; fi
fi
if [ -z "$IMAGE" ]; then
  # **컨테이너의 참조가 태그뿐이어도 여기로 온다**(17G L-3) — 바로 D 로 가지 않고 compose 핀을 시도한다.
  # 그 compose 는 `${VAR:?}` 참조라 **보간을 끄는 것이 전제**다(env 없는 셸에서도 선다).
  cand="$(docker compose -f docker/compose.yaml config --no-interpolate --format json 2>/dev/null \
    | jq -r '.services.postgres.image // empty' 2>/dev/null || true)"
  if _rc_pin_ok "$cand"; then IMAGE="$cand"; IMAGE_SRC="반입 트리 compose 의 digest 핀"; fi
fi
if [ -z "$IMAGE" ]; then
  case "${cand:-}" in
    *'${'*) _die "운영 postgres 의 digest 핀을 얻지 못했다 — 읽은 값이 **보간 꼴**이다(compose 의 \${…} 가 --no-interpolate 때문에 문자 그대로 건너온다). 그 값으로는 복원할 수 없다. 반입 트리의 docker/compose.yaml 에서 postgres 의 image: 를 보간 없는 digest 핀으로 둔 뒤 다시" 3 ;;
  esac
  _die "운영 postgres 의 digest 핀을 얻지 못했다 — 컨테이너의 참조도, 반입 트리 compose 의 참조도 digest 핀이 아니다(컨테이너는 **없거나 태그로 떴다** — 둘 다 이 갈래로 온다). **복원을 시작하지 않는다**(태그로 복원하면 다른 빌드로 떠 지문이 거짓으로 어긋날 수 있다). 반입 트리의 docker/compose.yaml 을 본다" 3
fi

rc_stamp="$(TZ=Asia/Seoul date '+%Y%m%dT%H%M%S')" \
  || _die "시각(KST)을 읽지 못했다 — 리허설 라벨을 지을 수 없다" 3
LABEL="restore-check-${rc_stamp}-$$"
echo "restore-check: 복원 점검을 시작한다 — 이미지 ${IMAGE}(${IMAGE_SRC}) · 사본 ${RC_CONTAINER} · 표식 ${LABEL}"

# ── 치움은 **라벨로** 고른다 — 이름이 아니다 ───────────────────────────────────
# trap 이라 실패 경로에서도 돈다(산문 판은 운영자가 마지막 두 줄을 치는 데 기댔고, 실패로 멈춘 자리가
# 다음 시도의 막다른 길이 됐다). 라벨 값이 이 run 의 것이므로 **남의 사본에는 닿지 않는다.**
RC_OUT="$(mktemp)" || _die "판정 문면을 받을 임시 자리를 만들지 못했다" 3
_rc_cleanup() {
  local ids left
  rm -f "$RC_OUT"
  ids="$(docker ps -aq --filter "label=${RC_LABEL_KEY}=${LABEL}" 2>/dev/null || true)"
  if [ -n "$ids" ]; then
    # 낱말 쪼개짐이 의도다 — 같은 표식의 컨테이너가 둘 이상일 수 있다.
    # shellcheck disable=SC2086
    docker rm -f -v $ids >/dev/null 2>&1 || true
  fi
  left="$(docker ps -aq --filter "label=${RC_LABEL_KEY}=${LABEL}" 2>/dev/null | grep -c '' || true)"
  [ "$left" = 0 ] \
    || echo "restore-check: 이 run 의 사본 ${left} 개가 남았다 — 'docker ps -a --filter label=${RC_LABEL_KEY}=${LABEL}' 로 보고 'docker rm -f -v' 로 치운다" >&2
}
trap _rc_cleanup EXIT

_rc_translate() { # <db-restore.sh 의 종료 코드>
  case "$1" in
    1) _die "db-restore 가 복원에 실패했거나 등식이 어긋났다(그 스크립트의 1) — 위 목록이 어느 측정인지 말한다. 그 백업으로 되살리지 않는다" 5 ;;
    # **`4` 는 그대로 통과시킨다**(cr r1 L-1 · vr r1 L-6). 머리말이 「`4` 만 같은 뜻으로 남긴다」고
    # 적었는데 앞 판의 `case` 는 넷이 아니라 셋이어서 `*` 가 받아 **`8`(모르는 코드)** 로 냈다.
    # 오늘은 닿지 않는다(복원 경로는 둘 다 `0` 으로 끝내고 끝 줄이 가른다) — 그러나 그 파일이 복원
    # 경로에서 `4` 를 내도록 바뀌는 날 래퍼가 「모르는 코드」로 오보하게 된다.
    4) echo "restore-check: **비교 불가** — db-restore 가 그 값을 직접 냈다. 표 내용 지문의 꼴이 양변에서 다르다(${BUNDLE})" >&2
       exit 4 ;;
    2) _die "db-restore 가 도구 부재로 섰다(그 스크립트의 2) — docker·jq·sha256sum·openssl 을 본다" 6 ;;
    3) _die "db-restore 가 대상 오류로 섰다(그 스크립트의 3) — 백업 산출물·사본 컨테이너·DB 이름을 본다" 7 ;;
    *) _die "db-restore 가 예상 밖의 종료 코드 $1 을 냈다 — 그 스크립트의 넷(1·2·3·4) 밖이다. 래퍼가 5·6·7 을 쓰므로 그대로 통과시키지 않는다" 8 ;;
  esac
}
rc=0
./tools/db-restore.sh "$BUNDLE" "$RC_CONTAINER" "$IMAGE" "$RC_DATABASE" "$LABEL" \
  > "$RC_OUT" 2>&1 || rc=$?
# 운영자가 그 줄들을 본다 — 판정 문면과 어긋남 목록이 그 안에 있다. 백업 manifest 에는 자격 값이 없다
# (`db-backup.sh` 가 `--no-role-passwords` 로 뜬다).
cat "$RC_OUT" >&2
[ "$rc" -eq 0 ] || _rc_translate "$rc"

# ── 끝 줄을 읽는다 — 아는 둘뿐이다 ────────────────────────────────────────────
last="$(tail -n1 "$RC_OUT" 2>/dev/null || true)"
case "$last" in
  *"전부 일치"*)
    echo "restore-check: 그 백업은 성하다 — 측정 전부 일치(${BUNDLE})"
    exit 0 ;;
  *"표 내용 지문은 재지 않았다"*)
    echo "restore-check: **비교 불가** — 복원은 성공했고 표 내용 지문만 옛 꼴이라 그 축을 재지 않았다. 행 수와 나머지 측정은 등식이다(${BUNDLE})"
    exit 4 ;;
esac
_die "복원은 끝났는데 판정 문면을 읽지 못했다 — 끝 줄이 아는 둘(「전부 일치」·「표 내용 지문은 재지 않았다」) 중 어느 것도 아니다. db-restore.sh 의 문면이 바뀌었으면 이 래퍼의 두 가지와 runbook §8.1 을 함께 고친다" 10

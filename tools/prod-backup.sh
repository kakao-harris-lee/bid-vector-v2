#!/usr/bin/env bash
# M17/17J — 운영 스택의 **정기 논리 백업 한 벌**을 뜨고, 뜬 것이 읽히는지 보고, 보관을 닫는다
# (runbook §8). 덤프 자체는 `tools/db-backup.sh` 가 뜬다 — 두 번째 구현을 두지 않는다.
#
#     ./tools/prod-backup.sh --env-file <운영 env> --state-dir <dir> --backup-dir <dir> \
#         --keep <N> --min-free-mb <N> --max-row-drop-pct <N> [--project <이름>] [--prune-only]
#
# **이 래퍼가 닫는 것 둘**: 「백업이 없다」와 「있는 백업을 백업 자신이 지운다」.
# 반입(`tools/prod-deploy.sh`)이 뜨는 백업은 반입이 있을 때만 있고 간격에 상한이 없다 — 17G 실측으로
# 최근 간격이 0.1~61.8 시간이고 그 앞 한 번이 452 시간이었다. 이 래퍼를 host 타이머에 걸면 최악 손실
# 구간이 **그 주기**로 묶인다(`OPEN-17G-NO-BACKUP-TIMER`).
#
# **막지 않는 것**(runbook §8 이 같은 목록을 싣는다):
#   · **같은 디스크**다 — 디스크·host 를 잃으면 백업도 함께 잃는다(17L).
#   · **측정과 덤프의 시점 차** — `db-backup.sh` 는 측정 질의를 먼저 돌리고 그 뒤에 덤프를 뜬다(두
#     트랜잭션이다). 아래 잠금은 **일회 러너**만 배제하므로 상주 app 의 쓰기가 그 사이에 들어올 수 있고,
#     그러면 manifest 의 행 수와 덤프 내용이 몇 행 어긋난다. 이 래퍼는 `db-backup.sh` 의 거동을 바꾸지
#     않는다(계약 D-1).
#   · **미실행** — 타이머가 뜨지 않으면 이 래퍼는 돌지 않고, 돌지 않은 service 는 실패하지 않는다
#     (`OPEN-17G-NO-MISSED-RUN-ALERT` · 받는 자리 M17/17K). 두는 것은 runbook §8 의 「가장 최근 정기
#     백업의 나이」 한 줄뿐이다.
#
# **전제를 기존 다섯 래퍼에서 그대로 베끼지 않았다.** 백업은 **postgres 컨테이너 하나를 읽는 일**이고,
# app 스택을 띄우는 데만 쓰이는 전제를 베끼면 그것이 어긋날 때마다 **백업이 없는 날**이 된다 — 이
# 스크립트의 목적과 정확히 반대다. 그래서 가름 질문이 하나다: **어긋나면 백업이 해롭거나 무가치한가.**
#   넣는 것 — 잠금 둘(반입과 직렬) · `pending` == `current`(반쯤 반입된 스택) · **반입 트리 == 그
#     release 의 커밋**(postgres 컨테이너를 찾는 compose 파일이 그 트리에서 읽힌다 — 다른 커밋의 배선이면
#     다른 프로젝트의 postgres 를 뜰 수 있다) · 해석된 `.name` == 잠금 이름 · compose 판 하한.
#   넣지 않는 것 — `_prod_images_match`(그 넷은 `bidvector/{app,web,proxy,ml-serving}` 이고 **postgres 는
#     그 집합에 없다**. compose 가 digest 로 핀한다) · `_prod_config_surface_ok`(app 컨테이너를 하나도
#     띄우지 않는다) · `_prod_oneoff_residue`(같은 사유 + 러너가 신호로 죽은 날마다 백업이 사라진다) ·
#     `_prod_jvm_env_log_free`(JVM 을 띄우지 않고 바깥 호출이 0 이라 URL 이 없다) · 일회 컨테이너 이름
#     충돌·신호 trap·`ExecStopPost`(읽기 점검의 **버릴 컨테이너는 뜬다** — 그 잔존을 라벨로 찾고
#     치우는 쪽을 골랐다. 사유 셋은 runbook §8.7 unit 블록의 그 주석에 있다).
#   그 셋을 넣지 않았다는 것은 `tools/prod-guards-check.sh` 가 **성공으로** 잰다(그 가드를 더하는 변이는
#   그 단언에서 선다).
#
# 종료 코드 — `db-backup.sh` 의 셋(1·2·3)과 이 래퍼의 둘(3·4)이 겹치므로 **옮겼다**. 번역을 하지 않으면
# 뜻이 반대인 둘이 같은 수로 만난다: 래퍼 3(전제를 고쳐야 한다) ↔ db-backup 3(대상이 틀렸다).
#
#   0  한 벌을 뜨고 읽기 점검·행 수 비교·보관 정리까지 끝났다
#   2  **`--prune-only` 가 미뤘다** — 복원 점검이 돌고 있어 보관 정리를 **한 줄도 못 돌렸다**.
#      그 run 의 유일한 일이 안 됐으므로 `0` 이 아니다(복원 점검의 `2` 와 같은 뜻 · 그 run 이 끝난 뒤
#      다시). **정기 run(백업 + 정리)에서 정리만 건너뛴 경우는 `0` 이다** — 백업은 섰고 정리는 매 run
#      `n − keep` 를 다시 세므로 다음 run 이 그 빚을 갚는다(runbook §8.7 의 `0` 행과 알려진 제한).
#   3  **이 래퍼의 전제 실패** — 인자 · 보관 디렉터리 · 반입 트리 · 반입 기록 · 여유 공간 하한
#   4  **미뤘다**(잠금 경합) — **경보를 울린다**(아래)
#   5  `db-backup.sh` 의 `1` — 측정·덤프 실패
#   6  `db-backup.sh` 의 `2` — 도구 부재
#   7  `db-backup.sh` 의 `3` — 사용법·대상 오류(컨테이너가 안 돈다 · 출력 자리가 비어 있지 않다)
#   8  **모르는 코드** — `db-backup.sh` 의 셋 밖
#   9  **뜬 것이 읽히지 않는다** — 그 벌은 staging 자리에 남고 보관 정리는 돌지 않았다
#  10  **표 수·행 수가 직전 정기 벌보다 줄었다** — 그 벌은 남고 보관 정리는 돌지 않았다
#  11  **보관 정리가 첫 패스에서 거절했다** — **아무것도 지우지 않았다**
#  12  보관 정리가 **둘째 패스에서** 멈췄다(검사 뒤에 대상이 바뀌었다) — 지운 수는 문면에 있다
#
# `1` 은 이 래퍼가 **내지 않는** 값이다 — 나오면 셸이 `set -e` 로 죽은 것이고 경보 대상이다.
# (`2` 는 위 열거대로 **낸다** — 앞 판은 이 줄에 `2` 를 함께 적어 같은 머리말 안에서 모순이었다.
#  `set -e` 로 죽은 종료 코드는 **그때 실패한 도구의 것**이므로 `2` 도 될 수 있다 — 손으로 돌린
#  `--prune-only` 의 `2` 를 미룸으로 읽을 때는 문면의 「미뤘다」를 함께 본다.)
# **그 진술은 「`1`·`2` 만」이 아니다**(cr r1 L-4): `set -e`·`pipefail` 로 죽는 자리는 그때 실패한 도구의
# 상태를 그대로 내므로, 번역해 쓰는 `5`~`12` 와 수가 겹칠 수 있다. 그래서 **번역 코드와 겹치는 도구
# 호출에는 `|| _die … 3` 을 붙인다**(아래 `jq` 자리가 그 하나다). 남는 자리는 경보가 받는다.
#
# **미룸(`4`)에 `10-defer.conf` 를 두지 않는다 — 다른 여섯 갈래와 반대 판단이다.** 수집·훑기의 미룸은
# 「다음 주기에 같은 일을 한다」라서 설계된 정상이다. 백업의 주기는 하루 한 번이고 미룬 날은 **그날
# 백업이 없는 날**이다 — 이 slice 가 세우려는 「손실 구간 상한」이 조용히 깨진다. 그래서 운다. 도달
# 경로는 좁다(runbook §8 이 시각의 유도를 적는다): 남는 것은 그 창에 운영자가 손으로 반입하는 경우고,
# 그때는 **반입이 자기 백업을 뜨므로** 데이터가 빠지지 않는다.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"
# shellcheck source=tools/prod-env.sh
. "$REPO_ROOT/tools/prod-env.sh"

_die() { echo "prod-backup: $1" >&2; exit "${2:-3}"; }

# 값 없는 플래그는 전제 실패(3)다 — `$# == 1` 인데 `shift 2` 를 하면 `set -e` 아래에서 스크립트가 **그
# 자리에서 1 로, 아무 말 없이** 죽는다(M15/15Q cr H-1 · 네 래퍼가 같은 가드를 쓴다).
_need() { [ "$#" -ge 2 ] || _die "$1 에 값이 없다 — 플래그 뒤에 값을 둔다" 3; }

# **정기 백업의 이름 꼴 — 한 자리에서 정의한다.** 반입 백업은 `<시각>-pre-<release>` 이므로 이 꼴을 가질
# 수 없고, 보관 정리는 **이 꼴만** 본다(계약 D-2). 앵커 둘(`^`·`$`)이 접두·접미·공백을 막는다.
BK_SCHEDULED_RE='^[0-9]{8}T[0-9]{6}-scheduled$'
# 뜨는 도중의 자리. **정기 꼴이 아니다** — 그래서 실패가 남긴 자리는 지울 대상도, 보관 계수도 아니다
# (반쯤 쓰인 벌이 옛 벌을 밀어내는 길이 구조적으로 없다).
BK_STAGING_PREFIX='.'
BK_STAGING_SUFFIX='-scheduled.partial'
# staging 자리의 이름 꼴 — 정기 꼴과 같은 자리에서 정의한다(계수가 이 꼴을 쓴다).
BK_STAGING_RE='^\.[0-9]{8}T[0-9]{6}-scheduled\.partial$'
BK_NEWLINE='
'
# **복원 점검과 서로 배제하는 잠금의 이름 — `tools/prod-restore-check.sh` 의 같은 상수와 글자가
# 같아야 한다.** 그쪽이 그 자리를 잡고 있으면 **보관 정리만 건너뛴다**(아래 `_bk_prune`) — 읽는 중인
# 벌을 지우는 길을 닫는다(code-review r1 M-1). `tools/prod-env.sh` 는 이 slice 에서 무접촉이라 상수를
# 그쪽으로 뽑지 않았고, 그래서 **두 리터럴의 등식을 가드가 잰다**.
BK_RESTORE_CHECK_LOCK_NAME=prod.restore-check.excl.lock

# <basename> <정규식> → **그 꼴인가.** 이름 꼴 판정은 전부 이 자리를 지난다.
#
# **개행을 먼저 거절한다 — 겹 둘의 둘째다.** verifier r1 L-1 을 닫는 것은 위의 **NUL 열거**이고
# (`-printf '%f\n'` 이 개행 든 이름을 두 항목으로 쪼개 후보를 부풀렸다), 이 거절은 그 위에 얹는 층이다.
#
# **이 층이 없어도 오늘의 bash 는 그 이름을 거절한다** — 실측: 이 host 의 bash 에서
# `[[ $'20261128T064000-scheduled\n20261127T064000-scheduled' =~ ^[0-9]{8}T[0-9]{6}-scheduled$ ]]` 는
# **거짓**이다(glibc `regexec` 를 `REG_NEWLINE` 없이 부르므로 `^`·`$` 가 문자열 경계만 본다).
# 두는 사유는 그 **의미에 기대지 않으려는 것**이다: `REG_NEWLINE` 을 켜는 판·다른 libc 에서는 `$` 가
# 줄 끝에서도 맞고, 그러면 이 술어가 조용히 「첫 줄만 보고」 통과한다. 개행이 한 글자도 없으면 그
# 정규식은 문자열 전체에만 맞으므로, 거절 하나가 그 축을 양방향으로 닫는다.
#
# **이 자리의 앞 문면은 틀렸다(수정 라운드 1 에서 정정).** 「NUL 만으로는 닫히지 않는다」고 적었는데
# 그 근거 실측이 **깨진 탐침**이었다 — `sed` 인용이 어긋나 정규식 추출이 **빈 값**이었고 빈 정규식은
# 무엇이든 통과한다. 뽑은 값의 비공허를 먼저 보지 않은 탓이다(이 저장소의 「게이트 정규식은 뽑은
# 수까지」 교훈과 같은 자리).
_bk_name_form_ok() { # <basename> <정규식>
  case "$1" in
    *"$BK_NEWLINE"*) return 1 ;;
  esac
  [[ "$1" =~ $2 ]]
}

ENVF="" STATE="" BACKUP_DIR="" PROJECT="" KEEP="" MIN_FREE_MB="" MAX_ROW_DROP_PCT="" PRUNE_ONLY=""
while [ "$#" -gt 0 ]; do
  case "$1" in
    --env-file) _need "$@"; ENVF="$2"; shift 2 ;;
    --state-dir) _need "$@"; STATE="$2"; shift 2 ;;
    --backup-dir) _need "$@"; BACKUP_DIR="$2"; shift 2 ;;
    --project) _need "$@"; PROJECT="$2"; shift 2 ;;
    --keep) _need "$@"; KEEP="$2"; shift 2 ;;
    --min-free-mb) _need "$@"; MIN_FREE_MB="$2"; shift 2 ;;
    --max-row-drop-pct) _need "$@"; MAX_ROW_DROP_PCT="$2"; shift 2 ;;
    --prune-only) PRUNE_ONLY=1; shift ;;
    *) _die "알 수 없는 인자: $1" 3 ;;
  esac
done
_usage="사용법: $0 --env-file <운영 env> --state-dir <dir> --backup-dir <dir> --keep <N> --min-free-mb <N> --max-row-drop-pct <N> [--project <이름>] [--prune-only]"
[ -n "$ENVF" ] && [ -n "$STATE" ] && [ -n "$BACKUP_DIR" ] \
  && [ -n "$KEEP" ] && [ -n "$MIN_FREE_MB" ] && [ -n "$MAX_ROW_DROP_PCT" ] || _die "$_usage" 3

# ── 값의 꼴 — **기본값을 지어내지 않는다** ─────────────────────────────────────
# 세 값은 전부 운영자 결정이고(runbook §8 이 유도를 적는다) 미설정이 기동 실패다. `0` 과 앞 0 을 받지
# 않는다: `--keep 0` 은 「전부 지운다」이고, 앞 0 은 운영자가 읽는 수와 다를 수 있다.
[[ "$KEEP" =~ ^[1-9][0-9]{0,2}$ ]] \
  || _die "--keep 은 1 이상 999 이하의 정수다(앞 0·0·공백을 받지 않는다 — 0 은 '전부 지운다'가 되는 값이다): ${KEEP}" 3
[[ "$MIN_FREE_MB" =~ ^[1-9][0-9]{0,7}$ ]] \
  || _die "--min-free-mb 는 1 이상의 정수(MB)다: ${MIN_FREE_MB}" 3
[[ "$MAX_ROW_DROP_PCT" =~ ^(0|[1-9][0-9]?|100)$ ]] \
  || _die "--max-row-drop-pct 는 0 이상 100 이하의 정수다(100 은 행 축을 끄는 값이다 — runbook §8): ${MAX_ROW_DROP_PCT}" 3
[ -r "$ENVF" ] || _die "운영 env 파일을 읽지 못했다: $ENVF" 3
[ -d "$STATE" ] || _die "상태 디렉터리가 없거나 디렉터리가 아니다: $STATE" 3
for _t in jq sha256sum df find; do
  command -v "$_t" >/dev/null 2>&1 || _die "${_t} 가 필요하다" 3
done
unset _t

# ── 보관 디렉터리 — **가장 센 표면**이다(쓸 자리이자 정리가 지울 자리) ─────────
# **만들지 않는다.** 경로를 잘못 대면 보관 회계가 0 에서 다시 서고 운영자는 그것을 알 길이 없다 —
# 자리를 세우는 것은 반입의 첫 백업이거나 운영자의 한 번이다(실행 상태 root 와 같은 규율).
case "$BACKUP_DIR" in
  /*) ;;
  *) _die "--backup-dir 는 절대 경로다(상대 경로는 부른 자리에 따라 다른 자리를 가리킨다): ${BACKUP_DIR}" 3 ;;
esac
[ -d "$BACKUP_DIR" ] \
  || _die "보관 디렉터리가 없거나 디렉터리가 아니다: ${BACKUP_DIR} — 만들지 않는다(경로를 잘못 대면 보관 회계가 0 에서 다시 선다). runbook §8 이 그 자리를 정한다" 3
# **심링크를 받지 않는다 — 인자 글자가 아니라 「풀린 경로」에 술어를 건다**(verifier r1 M-2).
# 앞 판은 `[ ! -L "$BACKUP_DIR" ]` 였고 **끝 슬래시 하나로 우회됐다**: `…/arch-link/` 는 `-L` 이
# 거짓이라(커널이 링크를 따라간다) 통과한 뒤 **링크 대상의 정기 벌을 지웠다**(실측 exit 0 · 1 개 삭제).
# **부모 성분**이 심링크인 꼴도 같은 구멍이었다 — `-L` 은 마지막 성분만 본다.
#
# 꼴을 열거하는 처방(끝 슬래시 제거 · `/./` 축약 · 성분마다 `-L`)은 다음 꼴에서 다시 열린다. 그래서
# **구성**으로 닫는다: **문법 정규화**(`realpath -ms` — 심링크를 풀지 않고 `/./`·끝 슬래시·`..` 만
# 접는다)와 **물리 해소**(`readlink -f`)가 **같아야** 한다. 「링크가 아니다」를 **문자 등식**으로
# 바꾼 것이다.
#
# **등식이 참이라고 「어느 성분도 심링크가 아니다」가 되지는 않는다**(verifier r2 L-8 — 앞 판의 주석이
# 그 역을 주장했고 거짓이다). 반례가 `link/..` 다: 문법 정규화는 `..` 를 **접어** 부모를 내고 물리
# 해소도 링크를 푼 뒤 부모를 내므로 **둘이 같다**. 그래도 해는 없다 — 그때 양변이 내는 값은 **실경로**
# 이고, 이 래퍼가 쓰는 `BACKUP_REAL` 이 바로 그 값이다(링크를 통과한 자리가 아니다). 이 술어가
# 보장하는 것은 「보관 자리로 쓰는 경로가 실경로와 문자로 같다」이고, 그것이 필요한 전부다.
# 실측: `link`·`link/`·`link/./` 는 갈리고 `target`·`target/`·`target/./`·`link/..` 는 같다.
bk_logical="$(realpath -ms -- "$BACKUP_DIR" 2>/dev/null || true)"
[ -n "$bk_logical" ] || _die "--backup-dir 의 문법 정규형을 구하지 못했다: ${BACKUP_DIR}" 3
BACKUP_REAL="$(readlink -f -- "$BACKUP_DIR" 2>/dev/null || true)"
[ -n "$BACKUP_REAL" ] || _die "보관 디렉터리의 절대 경로를 구하지 못했다: ${BACKUP_DIR}" 3
[ "$bk_logical" = "$BACKUP_REAL" ] \
  || _die "--backup-dir 의 경로에 심링크가 있다(${BACKUP_DIR} → 정규형 ${bk_logical} ≠ 실경로 ${BACKUP_REAL}) — 이 자리는 정리가 지울 것을 열거하는 원천이고, 링크 하나로 그 원천이 남의 디렉터리가 된다(끝 슬래시·부모 성분도 같다). 실제 디렉터리의 경로를 준다" 3
[ "$BACKUP_REAL" != / ] || _die "보관 디렉터리의 실경로가 / 다 — 받지 않는다" 3
bk_owner="$(stat -c '%u' "$BACKUP_REAL" 2>/dev/null || true)"
bk_mode="$(stat -c '%a' "$BACKUP_REAL" 2>/dev/null || true)"
[ "$bk_owner" = "$(id -u)" ] \
  || _die "보관 디렉터리의 소유자가 내가 아니다(${BACKUP_DIR} uid=${bk_owner:-?} ≠ $(id -u)) — 남의 자리에 백업을 쓰지 않고 남의 자리에서 지우지 않는다. runbook §8" 3
# 마지막 세 자리가 ugo 다. `022` = group/other 쓰기. 그 비트가 열려 있으면 다른 host 계정이 벌을
# **바꿔칠 수 있고**(지운 뒤 심링크를 둔다) 그 순간 정리의 열거가 남의 자리를 가리킨다.
{ [ -n "$bk_mode" ] && [ "$(( 8#${bk_mode: -3} & 8#022 ))" -eq 0 ]; } \
  || _die "보관 디렉터리의 권한을 읽지 못했거나 group/other 쓰기가 열려 있다(${BACKUP_DIR} mode=${bk_mode:-?}) — 그 자리에 쓸 수 있으면 벌을 바꿔칠 수 있다. 'chmod 755' 뒤에 다시(runbook §8)" 3
# **`index` 가 없으면 아무것도 하지 않는다.** 그 파일이 반입 백업(되돌림의 원천)과 정기 벌을 가르는
# 유일한 축이다 — 없으면 정리의 눈이 없고, `index` 없는 보관 디렉터리는 거의 확실히 **틀린 경로**다
# (그런 자리에 수백 MB 를 쓰는 것 자체가 해다). 첫 반입이 그 파일을 만든다(`prod-deploy.sh`).
BK_INDEX="${BACKUP_REAL}/index"
[ -f "$BK_INDEX" ] && [ -r "$BK_INDEX" ] \
  || _die "보관 디렉터리에 읽히는 index 파일이 없다: ${BK_INDEX} — 그 파일이 반입 백업과 정기 벌을 가르는 축이다(없으면 정리가 되돌림의 원천을 가릴 수 없다). 경로가 맞는지 먼저 본다" 3
# **빈 `index` 는 받지 않는다**(verifier r1 L-3 P12). 앞 판은 「읽히는 파일」만 요구했고, 그래서
# **빈 `index` 파일 하나를 둔 아무 디렉터리**가 보관 디렉터리로 통과해 그곳의 정기 이름 벌을 지웠다
# (실측). 운영 보관의 `index` 는 첫 반입부터 비지 않으므로(`prod-deploy.sh` 가 매 반입에 한 줄 더한다)
# 이 전제는 도는 host 를 멈추지 않는다 — 비어 있다는 것은 「반입이 한 번도 없었다」이고 그때는 정기
# 백업을 뜰 스택도 없다.
bk_index_lines="$(command grep -c '[^[:space:]]' "$BK_INDEX" 2>/dev/null || true)"
[ "${bk_index_lines:-0}" -ge 1 ] 2>/dev/null \
  || _die "보관 디렉터리의 index 가 비어 있다: ${BK_INDEX} — 반입이 한 번도 없었거나 **다른 디렉터리**다. 빈 index 하나로 아무 자리가 보관 디렉터리가 되는 길을 두지 않는다(그 자리의 정기 이름 벌을 지우게 된다)" 3
# **`--backup-dir` 와 `--state-dir` 가 서로를 안다**(cr r1 L-8). 반입은 백업을 `<state>/backups/…` 에 쓰고
# **그곳의 `index`** 에 등재한다(`tools/prod-deploy.sh`). 둘을 어긋나게 주면 반입 백업과 등재가 다른
# 디렉터리에 살고, 그러면 지울 대상 술어 ⑤(`index` 대조)가 **그 자리에서 공허해진다** — 지우는 코드의
# 눈 하나가 조용히 감긴다. 실경로로 맞댄다(둘 중 어느 쪽에 심링크가 있어도 위 등식이 먼저 선다).
bk_state_backups="$(readlink -f -- "${STATE}/backups" 2>/dev/null || true)"
[ -n "$bk_state_backups" ] && [ "$bk_state_backups" = "$BACKUP_REAL" ] \
  || _die "--backup-dir 가 --state-dir 의 backups 자리가 아니다(${BACKUP_REAL} ≠ ${bk_state_backups:-?}) — 반입은 <state>/backups 에 쓰고 **그곳의 index** 에 등재하므로, 둘이 어긋나면 정리가 반입 백업을 가리는 눈을 잃는다. 같은 자리를 준다(runbook §8.7 ①)" 3

# ── 잠금 둘 — 기존 다섯 래퍼와 **같은 순서** ───────────────────────────────────
# 경합은 `4`, 전제 실패는 `3`. 가르는 값은 문면이 아니라 `_PROD_LOCK_BUSY` 다.
_deferred_or_precondition() { [ -n "${_PROD_LOCK_BUSY:-}" ] && echo 4 || echo 3; }
PROJ_FOR_LOCK="${PROJECT:-$BIDVECTOR_PROD_PROJECT}"
_prod_project_lock "$PROJ_FOR_LOCK" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
_prod_lock "$STATE/.lock" "이 상태 디렉터리" || _die "$_PROD_LOCK_ERR" "$(_deferred_or_precondition)"
# **프로젝트 잠금과 배제 잠금이 같은 파일이 될 수 없다**(verifier r2 low 10 · 겹 둘의 둘째).
# 이름 공간은 `prod-restore-check.sh` 가 점(`.excl`)으로 갈랐고 — compose 프로젝트 이름에 점이 올 수
# 없으므로 **적법한** 값으로는 겹칠 수 없다 — 적법하지 않은 `--project` 값이 들어오는 창이 남는다
# (프로젝트 잠금은 `compose config` 의 이름 검사보다 **앞**이다). 그 창을 **유도된 경로의 등식**으로
# 닫는다: 이름을 열거하지 않고 두 파일 경로를 맞댄다.
[ "${BIDVECTOR_PROD_LOCK_DIR}/prod.${PROJ_FOR_LOCK}.lock" != "${BIDVECTOR_PROD_LOCK_DIR}/${BK_RESTORE_CHECK_LOCK_NAME}" ] \
  || _die "--project 가 복원 점검 배제 잠금과 **같은 파일**을 가리킨다(${PROJ_FOR_LOCK}) — 그러면 보관 정리가 자기 프로젝트 잠금과 부딪쳐 **언제나** 건너뛴다. 다른 프로젝트 이름을 준다" 3

# ── 이름 꼴의 계수 — **정의는 위 정규식 둘 하나씩이다**(계약 D-2) ─────────────
# 표지 줄이 정규식을 **손으로 다시 적던** 앞 판은 앵커 `^` 가 빠져 접두가 붙은 이름을 계수에 넣었다
# (cr r1 M-2 실측: 같은 셋에서 표지 줄은 3, 정리 술어는 1). 운영자가 §8.7 활성화 ⑥ 에서 읽는 수가
# 술어와 달랐다 — 보관 회계를 세우는 slice 에서 그 어긋남은 그 자체로 결함이다. 이제 세는 자리가
# 하나이고 그 자리가 `BK_SCHEDULED_RE`·`BK_STAGING_RE` 를 쓴다.
#
# 열거는 **NUL 구분**이다(verifier r1 L-1) — `-printf '%f\n'` 은 **개행 든 이름을 두 항목으로 쪼개**
# 후보를 부풀렸고, 쪼개진 조각 하나가 진짜 벌 이름과 같아져 **그 벌을 지운 뒤 11 로 섰다**(실측).
_bk_count_matching() { # <정규식>
  local re="$1" base n=0
  while IFS= read -r -d '' base; do
    if _bk_name_form_ok "$base" "$re"; then n=$(( n + 1 )); fi
  done < <(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\0' 2>/dev/null || true)
  printf '%s' "$n"
}
_bk_sched_count() { _bk_count_matching "$BK_SCHEDULED_RE"; }
_bk_staging_count() { _bk_count_matching "$BK_STAGING_RE"; }

# ── 보관 정리 — 「지울 대상」 술어. **이 파일에서 가장 위험한 코드다** ─────────
# **열거가 아니라 구성이다**: 「지우면 안 되는 것」의 목록은 새 이름 하나로 다시 열린다. 그래서 지워도
# 되는 것의 **모양을 하나로** 정하고 그 모양이 아닌 전부를 거절한다. 여섯 조건이 동시에 참이어야 한다.
_PRUNE_ERR=""
# <대상 basename> <새 벌 절대 경로(없으면 빈 값)> → 0 지워도 된다 · 1 거절(`_PRUNE_ERR`)
_bk_prunable() {
  local base="$1" fresh="$2" target real p ip
  _PRUNE_ERR=""
  # ⓪ 빈 변수·`/`·상위 경로에서 멈추는 겹. 아래 문자 등식이 이미 구조적으로 막지만, **지우는 줄 앞에서
  #    다시 부르는 함수**이므로 그 세 입력을 값으로도 본다.
  [ -n "$BACKUP_REAL" ] || { _PRUNE_ERR="보관 디렉터리 실경로가 빈 값이다"; return 1; }
  case "$BACKUP_REAL" in /?*) ;; *) _PRUNE_ERR="보관 디렉터리 실경로가 절대 경로가 아니다: ${BACKUP_REAL}"; return 1 ;; esac
  [ "$BACKUP_REAL" != / ] || { _PRUNE_ERR="보관 디렉터리 실경로가 / 다"; return 1; }
  [ -n "$base" ] || { _PRUNE_ERR="대상 이름이 빈 값이다"; return 1; }
  # ① **직계 자식의 이름**이다 — 경로 구분자도, `.`·`..` 도 아니다.
  case "$base" in
    */* | . | ..) _PRUNE_ERR="대상 이름이 직계 자식의 이름이 아니다: ${base}"; return 1 ;;
  esac
  # ② **정기 꼴**이다(앵커 둘). 반입 백업은 이 꼴을 가질 수 없고 staging 자리도 아니다.
  _bk_name_form_ok "$base" "$BK_SCHEDULED_RE" \
    || { _PRUNE_ERR="대상이 정기 백업의 이름 꼴이 아니다(개행이 들었을 수 있다): ${base}"; return 1; }
  target="${BACKUP_REAL}/${base}"
  case "$target" in
    "${BACKUP_REAL}/"?*) ;;
    *) _PRUNE_ERR="대상이 보관 디렉터리의 아래가 아니다: ${target}"; return 1 ;;
  esac
  # ③ **디렉터리이고 심링크가 아니다.** 링크면 가리키는 자리가 보관 밖일 수 있다.
  [ ! -L "$target" ] \
    || { _PRUNE_ERR="대상이 심링크다(${base} → $(readlink "$target" 2>/dev/null || echo '?')) — 링크는 보관 밖을 가리킬 수 있다"; return 1; }
  [ -d "$target" ] || { _PRUNE_ERR="대상이 디렉터리가 아니다: ${base}"; return 1; }
  real="$(readlink -f "$target" 2>/dev/null || true)"
  [ "$real" = "$target" ] \
    || { _PRUNE_ERR="대상의 실경로가 보관 디렉터리의 직계 자식이 아니다: ${base} → ${real:-?}"; return 1; }
  # ④ **이 run 이 방금 만든 벌이 아니다.** 시계가 뒤로 감겨 이름이 과거여도 경로 등식으로 빠진다.
  if [ -n "$fresh" ] && [ "$target" = "$fresh" ]; then
    _PRUNE_ERR="대상이 이 run 이 방금 만든 벌이다: ${base}"; return 1
  fi
  # ⑤ **`index` 에 등재돼 있지 않다.** 등재된 것은 반입 백업이고 되돌림의 원천이다. 세 꼴로 본다 —
  #    `index` 가 적은 글자 그대로 · 원문 보관 경로 아래 · 그 경로의 실경로.
  while IFS= read -r p; do
    [ -n "$p" ] || continue
    ip="$(readlink -f "$p" 2>/dev/null || printf '%s' "$p")"
    if [ "$p" = "$target" ] || [ "$p" = "${BACKUP_DIR%/}/${base}" ] || [ "$ip" = "$target" ]; then
      _PRUNE_ERR="대상이 index 에 등재돼 있다(반입 백업 — 되돌림의 원천이다): ${base}"
      return 1
    fi
  done <<EOF
${BK_INDEXED_PATHS:-}
EOF
  return 0
}

# ⑥ 「최근 `--keep` 개 밖」은 열거 쪽에서 센다. 이름이 시각이라 **사전식 = 시간순**이다.
# <새 벌 절대 경로(없으면 빈 값)> → 지운 수를 `BK_PRUNED` 에 둔다. 거절은 `exit 11`.
BK_PRUNED=0
BK_PRUNE_SKIPPED=""
_bk_prune() {
  local fresh="$1" base target n=0 keepn=0 cand=()
  # **복원 점검이 돌고 있으면 정리를 건너뛴다**(code-review r1 M-1). 그쪽은 `--backup-dir` 로 받은
  # 벌을 2~4 분 읽는데, 그 사이 이 정리가 **그 벌을 `rm -rf`** 하면 그쪽이 성한 백업에 「복원 실패」
  # 라는 거짓 음성을 낸다. 같은 잠금을 `-n` 으로 잡아 보고, 못 잡으면 **정리만** 건너뛴다 —
  # 백업 자체는 끝낸다(그쪽이 주목적이고, 다음 run 이 정리한다).
  # 잡았으면 정리가 끝날 때까지 쥔다(fd 는 스크립트 종료에 닫힌다) — 그 뒤에 시작한 복원 점검은
  # 자기 잠금을 못 잡고 미룬다. 먼저 잡은 쪽이 이기므로 창이 남지 않는다.
  BK_PRUNE_SKIPPED=""
  if ! _prod_lock "${BIDVECTOR_PROD_LOCK_DIR}/${BK_RESTORE_CHECK_LOCK_NAME}" "복원 점검"; then
    if [ -n "${_PROD_LOCK_BUSY:-}" ]; then
      BK_PRUNE_SKIPPED="복원 점검이 돌고 있다"
      BK_PRUNED=0
      return 0
    fi
    _die "복원 점검 잠금을 시험하지 못했다: ${_PROD_LOCK_ERR} — 보관 정리를 돌리지 않았다" 3
  fi
  # **`index` 가 깨졌으면 돌지 않는다.** 경로 칸이 없는 줄은 「어느 벌인지 모르는 등재」이고, 그 상태의
  # ⑤ 는 눈이 없다(빈 경로는 어느 후보와도 일치하지 않으므로 **보수 쪽이 아니다**).
  local idx_bad
  idx_bad="$(awk 'NF > 0 && NF < 2 { n++ } END { print n + 0 }' "$BK_INDEX")" \
    || _die "index 의 깨진 줄을 세지 못했다(${BK_INDEX}) — 판정 불가. **아무것도 지우지 않았다**" 11
  [ "$idx_bad" = 0 ] \
    || _die "index 에 경로 칸이 없는 줄이 ${idx_bad} 개다(${BK_INDEX}) — 그 줄이 가리키는 벌을 알 수 없으므로 **아무것도 지우지 않는다**. 그 줄을 고친 뒤 다시" 11
  # **원천을 읽는 쪽과 같은 추출이다**(cr r1 L-3). 앞 판은 awk 로 필드를 재조립해 `OFS` 한 칸으로
  # 다시 이었고, `tools/prod-deploy.sh` 는 `cut -d' ' -f2-` 로 **바이트 그대로** 읽는다 — 경로에 공백이
  # 둘 이상 연속하면 두 소비자가 다른 문자열을 보고 ⑤ 가 그 벌을 못 가린다.
  # **실패를 명시로 받는다**(cr r1 L-2). 앞 판은 `|| true` 라 awk 가 죽으면 **빈 목록**이 되고 ⑤ 가
  # 눈이 감긴 채 통과했다 — 바로 윗줄의 실패 처리와 방향이 반대였다.
  BK_INDEXED_PATHS="$(command grep -v '^[[:space:]]*$' "$BK_INDEX" | cut -d' ' -f2-)" \
    || _die "index 의 경로 칸을 읽지 못했다(${BK_INDEX}) — 판정 불가. **아무것도 지우지 않았다**" 11
  # 후보 열거 — **직계 자식만**. 정기 꼴이 아닌 이름(반입 백업 · staging 자리 · 운영자의 손 디렉터리)은
  # 여기서 빠지므로 지우지도, 멈추지도 않는다.
  # **NUL 구분이다**(verifier r1 L-1) — `'%f\n'` 은 개행 든 이름을 두 항목으로 쪼개 후보를 부풀렸고,
  # 쪼개진 조각 하나가 진짜 벌 이름과 같아져 **그 벌을 지운 뒤 11 로 섰다**(실측). NUL 이면 그 이름은
  # 한 항목이고 정규식(앵커 둘)에서 떨어진다 — 꼴 밖 이름과 같은 자리다.
  while IFS= read -r -d '' base; do
    [ -n "$base" ] || continue
    _bk_name_form_ok "$base" "$BK_SCHEDULED_RE" || continue
    [ -z "$fresh" ] || [ "${BACKUP_REAL}/${base}" != "$fresh" ] || continue
    cand+=("$base")
  done < <(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\0' 2>/dev/null | LC_ALL=C sort -z || true)
  # 남길 수는 `--keep` 이고, 새 벌이 있으면 그것이 한 자리를 쓴다.
  keepn="$KEEP"
  [ -z "$fresh" ] || keepn=$(( KEEP - 1 ))
  [ "$keepn" -ge 0 ] || keepn=0
  n="${#cand[@]}"
  if [ "$n" -le "$keepn" ]; then
    BK_PRUNED=0
    return 0
  fi
  # 지울 것 = 앞쪽(오래된 쪽) `n - keepn` 개.
  local doomed=("${cand[@]:0:$(( n - keepn ))}")
  # **패스 ①** — 전부 검사한다. 하나라도 어긋나면 **아무것도 지우지 않고** 멈춘다.
  for base in "${doomed[@]}"; do
    _bk_prunable "$base" "$fresh" \
      || _die "보관 정리를 거절했다 — ${_PRUNE_ERR}. **아무것도 지우지 않았다**(후보 ${#doomed[@]} 개 가운데 하나라도 어긋나면 멈춘다). 그 자리를 확인한 뒤 다시" 11
  done
  # **패스 ②** — 지운다. 술어를 `rm` **바로 앞에서 다시** 부른다(TOCTOU 창을 좁히고, 검사를 한 패스로
  # 줄이는 변이가 이 둘째 자리에서 선다).
  for base in "${doomed[@]}"; do
    # **둘째 패스의 거절은 `12` 다**(verifier r1 L-2). `11` 의 뜻을 「아무것도 지우지 않았다」로
    # **참으로** 유지하려면 이 자리가 다른 코드여야 한다 — 여기까지 왔다면 앞 반복이 이미 지웠을 수
    # 있다. 문면이 지운 수를 낸다.
    _bk_prunable "$base" "$fresh" \
      || _die "보관 정리를 멈췄다 — 검사 뒤에 대상이 바뀌었다: ${_PRUNE_ERR}. **지운 것 ${BK_PRUNED} 개**(11 과 달리 0 이 아닐 수 있다)" 12
    target="${BACKUP_REAL}/${base}"
    rm -rf -- "$target"
    BK_PRUNED=$(( BK_PRUNED + 1 ))
  done
  return 0
}

# ── `--prune-only` — 백업을 뜨지 않고 정리만 ────────────────────────────────────
# 운영 필요다(`--keep` 를 줄인 뒤 즉시 반영). 허락하는 **유일한** 새 거동이 「백업 없이 지우기」이고,
# 새 벌이 없으므로 최근 `--keep` 개를 그대로 남긴다.
#
# **자리가 덤프의 전제보다 앞이다**(cr r1 M-3). 앞 판은 반입 기록·`pending` 등식·release manifest·
# 트리 SHA·compose 해석·프로젝트 이름 등식 **뒤**였고, 그 일곱이 전부 이 갈래를 `3` 으로 끊었다 —
# 그런데 `--prune-only` 가 필요한 자리가 하필 그 전제가 흔들리는 자리다(§8.7 「끄는 법」이 쌓인 벌의
# 처방으로 이 플래그를 든다). 지우는 쪽의 안전은 위의 `--backup-dir` 경화와 여섯 조건 술어가 전부
# 들고, compose 를 한 번도 부르지 않는다. **잠금 둘은 그대로 쥔다** — 반입과의 직렬은 유지된다.
#
# **(2b) 의 「최악은 아무것도 지우지 않는다」를 사실로 고친다**(vr r1 L-3). 그 진술은 거짓이었다 —
# 빈 `index` 파일 하나를 둔 아무 디렉터리에서 그곳의 정기 이름 벌을 지웠다(실측). 지금은 **빈 `index`
# 거절**과 **`--state-dir` 등식**이 그 길을 닫는다. 그래서 남는 최악은 「옳은 보관 디렉터리에서
# `--keep` 를 작게 준 경우」이고 그때 정기 벌이 지워지는 것은 **이 플래그가 하는 일**이다.
if [ -n "$PRUNE_ONLY" ]; then
  _bk_prune ""
  # **아무것도 못 했으면 `0` 이 아니다**(팀장 결정 · verifier r2 M-2 · cr r2 M-3). 이 갈래의 유일한
  # 일이 보관 정리이므로, 경합으로 한 줄도 못 돌린 run 을 「정상」으로 내면 디스크 압박의 처방이
  # 조용히 아무 일도 하지 않은 셈이 된다. 정기 run 은 다르다 — 거기서는 백업이 섰고 다음 run 이 갚는다.
  [ -z "$BK_PRUNE_SKIPPED" ] \
    || _die "보관 정리를 한 줄도 돌리지 못했다 — ${BK_PRUNE_SKIPPED}. **미뤘다**(이 갈래의 유일한 일이 정리다). 그 run 이 끝난 뒤 다시" 2
  echo "prod-backup: 보관 정리만 돌았다(--prune-only) — 지운 정기 벌 ${BK_PRUNED} 개 · 남은 정기 벌 $(_bk_sched_count) 개 · staging 자리 $(_bk_staging_count) 개 · 보관 ${BACKUP_DIR}"
  exit 0
fi

# compose 판 하한 — `config`·`ps` 의 거동이 그 판에 달렸다. **`--prune-only` 뒤에 둔다**:
# 지우는 쪽은 compose 를 한 번도 부르지 않으므로 그 전제가 상관없다(cr r1 M-3).
_prod_compose_version_ok || _die "$_PROD_COMPOSE_VER_ERR" 3
# ── 반입 기록과 트리 ───────────────────────────────────────────────────────────
rel="$(cat "$STATE/current" 2>/dev/null || true)"
[ -n "$rel" ] || _die "반입 기록이 없다($STATE/current) — 반입 전에는 백업할 스택이 없다" 3
_prod_valid_tag "$rel" \
  || _die "반입 기록이 release 태그 모양이 아니다($STATE/current) — 손상됐다. 반입 기록을 먼저 본다" 3
pending="$(cat "$STATE/pending" 2>/dev/null || true)"
if [ -n "$pending" ] && [ "$pending" != "$rel" ]; then
  _die "끝나지 않은 반입이 있다(pending=${pending} · current=${rel}) — 무엇이 떠 있는지 모르는 상태다. 그 반입은 **직전에 자기 백업을 떴다**. 먼저 되돌리거나 반입을 마친다(runbook 「되돌림 — 반입이 실패했을 때」)" 3
fi
MAN="$STATE/releases/${rel}.manifest"
[ -r "$MAN" ] || _die "release manifest 가 없다: ${rel}(${MAN}) — 반입 트리 등식을 세울 수 없다" 3
_prod_git_sha_match "$MAN" || _die "${_PROD_GIT_SHA_ERR} — 백업하지 않는다(이 트리의 compose 가 postgres 컨테이너를 찾는 원천이다)" 3

COMPOSE=("${BIDVECTOR_PROD_COMPOSE[@]}" --env-file "$ENVF")
[ -z "$PROJECT" ] || COMPOSE+=(-p "$PROJECT")
export BIDVECTOR_RELEASE_TAG="$rel"
cfg="$("${COMPOSE[@]}" config --format json 2>/dev/null)" || _die "운영 compose 를 해석하지 못했다" 3
# **`jq` 의 상태를 명시로 받는다**(cr r1 L-4 · vr r1 L-4). `|| _die` 가 없으면 `pipefail` 아래에서
# jq 가 죽을 때 **jq 의 상태(5)가 그대로 나간다** — `5` 는 이 래퍼가 「db-backup 의 측정·덤프 실패」로
# 번역해 쓰는 값이라 운영자를 엉뚱한 자리로 보낸다(17J 가 번역을 들인 첫 래퍼라 여기서만 뜻이 겹친다).
# 두 줄 아래의 빈 값 검사와 중복이 아니다 — 그쪽은 jq 가 **성공**했을 때의 축이다.
PROJ="$(printf '%s' "$cfg" | jq -r .name)" \
  || _die "운영 compose 의 프로젝트 이름을 읽지 못했다(해석 출력이 JSON 이 아니다) — 판정 불가" 3
{ [ -n "$PROJ" ] && [ "$PROJ" != null ]; } || _die "해석된 compose 프로젝트 이름을 읽지 못했다" 3
[ "$PROJ" = "$PROJ_FOR_LOCK" ] \
  || _die "해석된 프로젝트 이름이 잠금을 잡은 이름과 다르다: ${PROJ} ≠ ${PROJ_FOR_LOCK} — 내가 뜨는 컨테이너가 내가 잠근 프로젝트의 것이라는 진술이 서지 않는다" 3

# ── 대상 컨테이너 ─────────────────────────────────────────────────────────────
# `ps -q`(도는 것만)로 묻는다 — 멈춘 postgres 는 덤프를 뜰 수 없으므로 여기서 사유를 말하는 쪽이
# `db-backup.sh` 의 「동작 중이 아니다」보다 먼저 선다. **파이프를 물리지 않는다**: `docker … | head` 는
# SIGPIPE 로 docker 를 죽일 수 있고 `pipefail` 아래에서 그 141 이 다른 사유로 읽힌다.
pgc_raw="$("${COMPOSE[@]}" ps -q postgres 2>/dev/null || true)"
PGC="$(printf '%s\n' "$pgc_raw" | sed -n '1p')"
[ -n "$PGC" ] \
  || _die "운영 postgres 컨테이너를 찾지 못했다(프로젝트 ${PROJ} — 멈춰 있거나 없다) — 백업하지 않는다. 'docker compose -p ${PROJ} ps -a postgres' 로 본다" 3

# ── 여유 공간 하한 — **뜨기 전에** 선다 ────────────────────────────────────────
# 디스크를 채워 운영 DB 를 멈추는 백업은 백업이 아니다. `df -P` 는 한 줄로 내므로 긴 장치 이름에서도
# 칸이 밀리지 않는다.
avail_mb="$(df -Pm -- "$BACKUP_REAL" 2>/dev/null | awk 'NR == 2 { print $4 }' || true)"
[[ "$avail_mb" =~ ^[0-9]+$ ]] \
  || _die "보관 디렉터리의 여유 공간을 읽지 못했다(${BACKUP_DIR}) — 판정 불가" 3
[ "$avail_mb" -ge "$MIN_FREE_MB" ] \
  || _die "여유 공간이 하한에 못 미친다(${avail_mb} MB < ${MIN_FREE_MB} MB · ${BACKUP_DIR}) — 뜨지 않는다. 디스크를 채워 운영 DB 를 멈추는 백업은 백업이 아니다(runbook §8)" 3

# ── 뜬다 — staging 이름으로 ────────────────────────────────────────────────────
STAMP="$(TZ=Asia/Seoul date '+%Y%m%dT%H%M%S')" || _die "시각(KST)을 읽지 못했다" 3
STAGE="${BACKUP_REAL}/${BK_STAGING_PREFIX}${STAMP}${BK_STAGING_SUFFIX}"
FINAL="${BACKUP_REAL}/${STAMP}-scheduled"
[ ! -e "$STAGE" ] \
  || _die "staging 자리가 이미 있다: ${STAGE} — 앞 run 이 실패로 남긴 자리이거나 시계가 뒤로 감겼다. 무엇인지 확인한 뒤 치우고 다시(runbook §8)" 3
[ ! -e "$FINAL" ] \
  || _die "그 시각의 정기 벌이 이미 있다: ${FINAL} — 시계가 뒤로 감겼거나 같은 초에 두 번 돌았다" 3

# **번역은 한 자리에서 한다.** `db-backup.sh` 의 코드 집합과 이 `case` 가 이름으로 받는 집합이 같은지,
# 그리고 번역해 내는 값이 그 집합과 겹치지 않는지를 `tools/prod-guards-check.sh` 가 등식으로 잰다 —
# `db-backup.sh` 에 코드를 더하면 여기와 runbook §8 의 표를 함께 고치게 된다.
_bk_translate() { # <db-backup.sh 의 종료 코드>
  case "$1" in
    1) _die "db-backup 이 측정·덤프에 실패했다(그 스크립트의 1) — 위 사유를 본다. staging 자리 ${STAGE} 가 남았고 보관 정리는 돌지 않았다" 5 ;;
    2) _die "db-backup 이 도구 부재로 섰다(그 스크립트의 2) — docker·jq·sha256sum 을 본다" 6 ;;
    3) _die "db-backup 이 대상 오류로 섰다(그 스크립트의 3) — 컨테이너가 동작 중이 아니거나 출력 자리가 비어 있지 않다" 7 ;;
    *) _die "db-backup 이 예상 밖의 종료 코드 $1 을 냈다 — 그 스크립트의 셋(1·2·3) 밖이다. 래퍼가 5·6·7 을 쓰므로 그대로 통과시키지 않는다" 8 ;;
  esac
}
rc=0
./tools/db-backup.sh "$PGC" "$STAGE" >/dev/null || rc=$?
[ "$rc" -eq 0 ] || _bk_translate "$rc"

# ── 뜬 것이 읽히는가 — **운영 컨테이너 밖에서** 본다(계약 D-4) ─────────────────
# 끝까지 쓰이지 않은 덤프는 「백업이 있다」가 아니다. manifest 의 sha256 은 **덤프를 뜬 뒤에** 재므로
# **잘린 덤프에서도 맞는다** — 아카이브를 실제로 **읽어** 보는 것만이 그 축을 본다.
#
# **버릴 컨테이너에서 돈다**(code-review r1 M-5). 앞 판은 `docker exec` 로 **운영 postgres 안에서**
# 아카이브를 두 번 읽었다. 파일 시스템 축은 닫혀 있었지만(`/dev/null` 만 쓴다) **cgroup** 축이 열려
# 있었다 — 운영 postgres 서비스는 `mem_limit` 를 갖고 `docker exec` 로 띄운 프로세스는 그 cgroup 안에서
# 돈다. 그래서 400 MB 아카이브의 압축 해제·전수 읽기가 **운영 DB 의 메모리·CPU 예산을 썼다**. 이
# slice 는 「백업이 운영을 해치지 않는다」를 여유 공간 하한까지 두어 가며 세운다 — 같은 기준이면 이
# 축도 운영 밖이어야 한다. 그리고 **6 초라는 실측 자체가 버릴 컨테이너에서 잰 수**였으므로(§8.7 의
# 유도), 자리를 옮기면 유도와 현물이 같아진다(cr r1 O-1 이 가리킨 어긋남).
#
# 이미지는 **운영 postgres 컨테이너의 참조 그대로**다. 이 자리는 postgres 가 **도는 중**일 때만
# 닿으므로(위 `ps -q`) 그 참조는 늘 읽힌다 — 복원 점검의 네 갈래가 필요 없다.
# **digest 핀을 요구하지 않는다**: 그 요구의 사유는 「세션 설정이 갈려 **지문**이 거짓으로 어긋난다」
# 이고(복원 점검), 여기서 묻는 것은 지문이 아니라 「아카이브가 읽히는가」다.
# 참조를 읽지 못하면 **운영 컨테이너 안으로 퇴화**한다 — 거기서 멈추면 백업이 없는 날이 된다.
PGIMG="$(docker inspect --type container -f '{{.Config.Image}}' "$PGC" 2>/dev/null || true)"
read_where="버릴 컨테이너"
if [ -z "$PGIMG" ]; then
  read_where="운영 컨테이너(참조를 읽지 못해 퇴화 — runbook §8.7 알려진 제한)"
fi
# **라벨과 상한**(code-review r2 M-6 · L-4). 라벨이 있으면 잔존을 **찾을 수 있다**:
#   docker ps -a --filter label=bidvector.readcheck --format '{{.Names}} {{.Status}}'
# 상한의 근거는 한 줄이다 — 읽기 점검은 **스트리밍 순차 읽기**다(실측 6 초 · TOC 302 줄 · 전수 읽기의
# 출력은 `/dev/null` 로 버린다). 버퍼는 객체 하나 크기이므로 `--memory 1g` 는 그 실측의 두 자리 위이고,
# `--cpus 2` 는 아침 사슬(05:30 승격 · 07:10 수집)과 코어를 다투지 않게 한다. 상한이 **없으면**
# 이 컨테이너가 host 의 메모리를 다 쓸 수 있고, 그것이 깨진 덤프의 처방이 될 수는 없다.
BK_READ_LABEL=bidvector.readcheck
BK_READ_MEM=1g
BK_READ_CPUS=2
# <인자…> → 읽기 점검 한 걸음. 버릴 컨테이너가 서면 그쪽, 아니면 운영 컨테이너 안.
_bk_pg_restore() {
  if [ -n "$PGIMG" ]; then
    docker run --rm -i --network none --security-opt no-new-privileges:true \
      --label "${BK_READ_LABEL}=${STAMP}" --memory "$BK_READ_MEM" --cpus "$BK_READ_CPUS" \
      --entrypoint pg_restore "$PGIMG" "$@"
  else
    docker exec -i "$PGC" pg_restore "$@"
  fi
}
# **`docker run` 자신의 실패는 덤프의 상태가 아니다**(code-review r2 M-6). 125(기동 거부) ·
# 126(실행 불가) · 127(없음)은 아카이브를 **한 바이트도 읽지 않고** 돌아온다. 앞 판은 그 셋을
# `9`(뜬 것이 읽히지 않는다)로 번역해 **성한 백업을 깨진 것으로** 불렀고, 처방도 거꾸로 갔다 —
# 운영자는 덤프를 의심하는데 고칠 것은 이미지·런타임이다. `3`(래퍼의 전제 실패)으로 가른다.
# stderr 은 버리지 않는다 — 앞 판은 `2>/dev/null` 로 **사유를 지웠다**(cr r2 L-4).
_bk_rerr_tail() { tr -d '\000' < "$BK_RERR" 2>/dev/null | tr '\n' ' ' | tail -c 300 || true; }
_bk_read_guard() { # <rc> <걸음 이름> — 기동 실패면 3 으로 선다. 아니면 돌아온다.
  case "$1" in
    125|126|127)
      _die "읽기 점검의 **도구가 뜨지 않았다**(${2} 종료 ${1} — 125 기동 거부 · 126 실행 불가 · 127 없음). 그 종료는 **덤프의 상태가 아니다**: 아카이브를 한 바이트도 읽지 않았다. 뜬 벌은 staging 이름 그대로 남았고 보관 정리는 돌지 않았다. 고칠 것은 이미지·런타임이다(${read_where} · 이미지 ${PGIMG:-없음}). **버릴 컨테이너 갈래였으면** 잔존을 ${BK_READ_LABEL} 라벨로 찾고, **퇴화 갈래(위 ${read_where})였으면 그 컨테이너는 애초에 뜨지 않았다** — 운영 컨테이너 안에서 pg_restore 를 띄우지 못한 것이다. stderr 끝: $(_bk_rerr_tail)" 3 ;;
  esac
  return 0
}
# 목록·SQL **내용**은 어느 출력으로도 건너오지 않는다 — 줄 수만 센다.
TOC="$(mktemp)" || _die "읽기 점검의 임시 자리를 만들지 못했다" 3
BK_RERR="$(mktemp)" || _die "읽기 점검의 오류 기록 자리를 만들지 못했다" 3
trap 'rm -f "$TOC" "$BK_RERR"' EXIT
rc=0
_bk_pg_restore --list < "${STAGE}/db.dump" > "$TOC" 2>"$BK_RERR" || rc=$?
_bk_read_guard "$rc" 'pg_restore --list'
[ "$rc" -eq 0 ] \
  || _die "뜬 덤프의 TOC 가 읽히지 않는다(pg_restore --list 종료 ${rc} · ${read_where}) — 끝까지 쓰이지 않았거나 손상됐다. staging 자리 ${STAGE} 를 남겼고 **보관 정리는 돌지 않았다**(새 벌이 깨졌는데 옛 벌을 지우지 않는다). stderr 끝: $(_bk_rerr_tail)" 9
TOC_N="$(grep -c '' "$TOC" || true)"
[ "$TOC_N" -ge 1 ] \
  || _die "뜬 덤프의 TOC 가 한 줄도 나오지 않았다(종료 0 이었다 · ${read_where}) — 빈 아카이브다. staging 자리 ${STAGE} 를 남겼고 보관 정리는 돌지 않았다" 9
rm -f "$TOC"
# **걸음이 둘인 사유는 실측이다**(2026-12-02 · 버릴 사본 · 운영 백업은 읽기만):
#   · `--list` 는 **TOC 만** 읽는다. 404,636,269 바이트 덤프를 100 바이트·100 KB 로 자르면 rc 1 인데
#     **1 MB·200 MB(절반)로 자르면 rc 0 에 TOC 302 줄**이다 — 데이터 구간의 절삭을 보지 못한다.
#     그래서 이 걸음이 하는 일은 **비공허 계수**다.
#   · `-f /dev/null` 은 아카이브를 **끝까지 순차로** 읽는다. 같은 덤프에서 1 MB·200 MB·**한 바이트
#     모자란 404,636,268** 전부 rc 1 이고 온전한 덤프는 rc 0 이다(6 초).
rc=0
_bk_pg_restore -f /dev/null < "${STAGE}/db.dump" >/dev/null 2>"$BK_RERR" || rc=$?
_bk_read_guard "$rc" 'pg_restore -f /dev/null'
[ "$rc" -eq 0 ] \
  || _die "뜬 덤프를 끝까지 읽지 못했다(pg_restore -f /dev/null 종료 ${rc} · ${read_where}) — 데이터 구간이 잘렸거나 손상됐다(TOC 는 ${TOC_N} 줄로 읽혔다 — 그 걸음만으로는 데이터 절삭이 보이지 않는다). staging 자리 ${STAGE} 를 남겼고 **보관 정리는 돌지 않았다**. stderr 끝: $(_bk_rerr_tail)" 9
rm -f "$BK_RERR"
trap - EXIT

# ── 측정을 읽는다 — **staging 자리에서**(아직 정기 이름이 아니다) ────────────────
# **`mv` 가 모든 점검 뒤로 내려갔다**(verifier r1 L-5 · M-1 · L-3 P7). 앞 판은 읽기 점검 직후에
# 정기 이름으로 옮겼고, 그래서 그 뒤에 서는 `9`·`10` 이 **불량·의심 벌을 정기 이름으로 남겼다**:
#   · `9`(manifest 를 못 읽는다)의 문면은 「staging 자리를 남겼다」인데 실제로는 정기 이름이었다(L-5).
#   · `10`(행·표 감소)이 남긴 의심 벌이 **다음 run 의 비교 기준**이 됐고(M-1 로 이어지는 경로),
#     `--prune-only --keep 1` 은 **감소 전의 성한 벌을 지우고 의심 벌을 남겼다**(L-3 P7).
# 점검을 다 지난 뒤에만 옮기면 셋이 함께 닫힌다 — 서는 run 의 벌은 **정기 꼴이 아니므로** 보관 계수에
# 들지도, 정리의 후보가 되지도, 비교 기준이 되지도 않는다. 그 자리는 표지 줄의 `staging 자리` 계수가
# 드러내고(cr r1 M-4) 치우는 길은 runbook §8.7 에 있다.
#
# 표가 통째로 사라지는 사고를 조용히 넘기지 않는다. **표 수는 문턱이 없다**(줄면 무조건 운다).
# **행 수는 문턱이 있다** — 세션·`outbox` 정리로 정상 감소가 있다.

# <manifest 경로> → 표 수와 행 합을 `_BK_M_TABLES`·`_BK_M_ROWS` 에 둔다. 읽지 못하면 1(판정 불가).
#
# **부재를 0 으로 접지 않는다**(verifier r1 M-1 의 P5c). 앞 판의 `// {}` 는 `measurements.tables` 가
# **없는** manifest 를 0 표·0 행으로 읽어 「줄지 않았다」를 거짓으로 참으로 만들었다. `jq -e` 로 키의
# 존재와 꼴을 먼저 요구하고, 행 칸이 수가 아니면 jq 가 죽어 **판정 불가**로 온다(fail-closed).
_BK_M_TABLES=""
_BK_M_ROWS=""
_bk_measure() { # <manifest 경로>
  local man="$1" out
  _BK_M_TABLES=""
  _BK_M_ROWS=""
  [ -r "$man" ] || return 1
  out="$(jq -e -r '
      if (.measurements | type) != "object" then error("measurements 가 object 가 아니다")
      elif (.measurements | has("tables") | not) then error("tables 칸이 없다")
      elif (.measurements.tables | type) != "object" then error("tables 가 object 가 아니다")
      elif (.measurements.tables | length) < 1 then error("tables 가 비었다")
      else "\(.measurements.tables | length) \([.measurements.tables[].rows | tonumber] | add // 0)"
      end' "$man" 2>/dev/null)" || return 1
  _BK_M_TABLES="${out%% *}"
  _BK_M_ROWS="${out##* }"
  { [[ "$_BK_M_TABLES" =~ ^[0-9]+$ ]] && [[ "$_BK_M_ROWS" =~ ^[0-9]+$ ]]; } || return 1
  return 0
}

# **방금 뜬 벌의 측정을 못 읽으면 `10`(판정 불가)이다** — `9`(뜬 것이 읽히지 않는다)와 가른다
# (cr r1 L-6 ⓐ: 앞 판은 이 자리도 `9` 라 §8.7 표의 뜻과 달랐다).
_bk_measure "${STAGE}/manifest.json" \
  || _die "방금 뜬 벌의 manifest 로 판정이 서지 않는다(${STAGE}/manifest.json — measurements.tables 가 없거나 행 칸이 수가 아니다). 그 벌은 **staging 이름 그대로** 남았고 보관 정리는 돌지 않았다" 10
new_tables="$_BK_M_TABLES"
new_rows="$_BK_M_ROWS"

# 직전 정기 벌 — 이름순 마지막. **새 벌은 아직 staging 이름이므로 뺄 필요가 없다.**
#
# **비교 기준은 디렉터리여야 하고 심링크여서는 안 된다**(verifier r2 low 6). 앞 판은 이름 꼴만 보고
# 골랐다 — 보관 자리에 `20991231T000000-scheduled` 라는 **심링크**를 두면 그것이 기준이 되고,
# 가리키는 곳의 `manifest.json` 이 측정을 정한다. 지우는 쪽(`_bk_prunable`)은 심링크를 **거절**하므로
# 그 벌은 영원히 남고, 비교 기준은 보관 밖의 파일이 쥔다. 지우는 술어와 비교하는 술어가 **같은 모양의
# 대상 집합**을 봐야 한다 — 그래서 여기서도 `-L` 과 `-d` 를 묻는다.
#
# **미래 이름은 기준이 될 수 없다**(verifier r2 low 5). 이름이 시각이고 사전식 = 시간순이므로, 어떤
# 사유로든 `STAMP` 보다 뒤인 이름이 들어오면 그것이 **영원한** 기준이 된다(다음 run 도, 그 다음도).
# 그러면 매일의 비교가 그 한 벌에 묶이고 보관 정리는 `--keep` 자리 하나를 그것에 내준다. 이름이
# 뒤인 벌을 **거절**하고 사람을 부른다 — 시계가 뒤로 갔거나 손으로 만든 이름이고, 둘 다 판단이 필요하다.
PREV_SCHED=""
while IFS= read -r -d '' base; do
  [ -n "$base" ] || continue
  _bk_name_form_ok "$base" "$BK_SCHEDULED_RE" || continue
  [ ! -L "${BACKUP_REAL}/${base}" ] \
    || _die "보관 자리의 정기 이름 ${base} 가 **심링크**다 — 비교 기준이 보관 밖을 가리키고, 지우는 술어는 그것을 거절하므로 그 자리는 영원히 남는다. 손으로 확인한 뒤 걷는다(그 벌은 **아무것도 지우지 않고** 선다)" 10
  [ -d "${BACKUP_REAL}/${base}" ] \
    || _die "보관 자리의 정기 이름 ${base} 가 디렉터리가 아니다 — 벌의 모양이 아니다. 손으로 확인한 뒤 걷는다" 10
  [ ! "$base" '>' "${STAMP}-scheduled" ] \
    || _die "보관 자리에 **지금보다 뒤인** 정기 이름이 있다(${base} > ${STAMP}-scheduled) — 그러면 그것이 영원한 비교 기준이 되고 보관 자리 하나를 영구히 차지한다. 시계가 뒤로 갔거나 이름을 손으로 만든 것이다. 그 벌을 치우거나 이름을 고친 뒤 다시(**아무것도 지우지 않았다**)" 10
  PREV_SCHED="$base"
done < <(find "$BACKUP_REAL" -mindepth 1 -maxdepth 1 -printf '%f\0' 2>/dev/null | LC_ALL=C sort -z || true)
cmp_line="직전 정기 벌이 없다 — 비교를 건너뛰었다(정기 벌이 0 개인 **진짜 첫 run**)"
if [ -n "$PREV_SCHED" ]; then
  # **있는데 못 읽으면 운다**(verifier r1 M-1). 앞 판은 `[ -r … ]` 를 `if` 조건에 달아, manifest 가
  # **없는**(지워진 · 미래 이름의 빈 디렉터리) 벌에서 비교를 **조용히 끄고** 끝 줄에 「첫 run」이라고
  # 거짓으로 적었다(실측 P5·P4 — 행 50 % 감소에서 exit 0). 부재와 손상이 같은 방향으로 가야 한다.
  _bk_measure "${BACKUP_REAL}/${PREV_SCHED}/manifest.json" \
    || _die "직전 정기 벌이 있는데 그 측정을 읽지 못했다(${PREV_SCHED} — manifest 가 없거나 measurements.tables 가 없다) — **비교가 서지 않는다**. 방금 뜬 벌은 staging 이름으로 남았고 보관 정리는 돌지 않았다. 그 벌을 확인해 치운 뒤 다시(미래 이름의 빈 디렉터리는 이후 모든 run 의 비교를 끈다)" 10
  old_tables="$_BK_M_TABLES"
  old_rows="$_BK_M_ROWS"
  [ "$new_tables" -ge "$old_tables" ] \
    || _die "표 **수**가 직전 정기 벌보다 줄었다(${new_tables} < ${old_tables} · 직전 ${PREV_SCHED}) — 표가 통째로 사라졌을 수 있다. 방금 뜬 벌은 **staging 이름으로** 남았고 보관 정리는 돌지 않았다. 마이그레이션이 표를 지웠다면 그 사실을 확인하고 runbook §8.7 의 처방을 따른다" 10
  # 정수 산술로 본다 — `new * 100 < old * (100 - pct)` 가 「pct % 넘게 줄었다」다.
  if [ "$old_rows" -gt 0 ] \
     && [ "$(( new_rows * 100 ))" -lt "$(( old_rows * (100 - MAX_ROW_DROP_PCT) ))" ]; then
    _die "행 수가 직전 정기 벌보다 문턱 넘게 줄었다(${new_rows} < ${old_rows} 의 $(( 100 - MAX_ROW_DROP_PCT ))% · 문턱 ${MAX_ROW_DROP_PCT}% · 직전 ${PREV_SCHED}) — 방금 뜬 벌은 **staging 이름으로** 남았고 보관 정리는 돌지 않았다. 정상 감소라면 --max-row-drop-pct 를 본다(runbook §8.7)" 10
  fi
  cmp_line="직전 정기 벌 ${PREV_SCHED} 대비 표 ${old_tables}→${new_tables} · 행 ${old_rows}→${new_rows}(문턱 ${MAX_ROW_DROP_PCT}%)"
fi

# ── 점검을 다 지났다 — 정기 이름으로 옮긴다 ────────────────────────────────────
# `mv -T` 와 부재 단언 둘 — 대상이 디렉터리로 있으면 맨 `mv` 는 그 **안으로** 옮긴다.
[ ! -e "$FINAL" ] || _die "옮길 자리가 그 사이에 생겼다: ${FINAL}" 3
mv -T "$STAGE" "$FINAL" || _die "성한 벌을 정기 이름으로 옮기지 못했다(${STAGE} → ${FINAL})" 3

# ── 성한 벌을 확인한 **뒤에만** 보관을 닫는다(계약 D-3) ────────────────────────
_bk_prune "$FINAL"

# 표지 줄만 낸다 — 산출물 전문도, manifest 전문도, 목록 내용도 찍지 않는다.
echo "prod-backup: ${STAMP}-scheduled · release ${rel} · 표 ${new_tables} · 행 ${new_rows} · ${cmp_line} · 읽기 점검 TOC ${TOC_N} 줄 + 전수 읽기 통과(${read_where}) · 보관 $(_bk_sched_count) 벌(지움 ${BK_PRUNED}${BK_PRUNE_SKIPPED:+ · **정리 건너뜀**: ${BK_PRUNE_SKIPPED}}) · staging 자리 $(_bk_staging_count) 개 · 여유 ${avail_mb} MB"

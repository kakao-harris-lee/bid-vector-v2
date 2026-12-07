#!/usr/bin/env bash
# M17/17F — **커밋된 blob 하나를 집어 흘리는 술어**. 실행 파일이 아니라 `source` 로 읽는 조각이다
# (`tools/prod-env.sh`·`tools/local-tls-env.sh` 와 같은 형태 — 실행 비트를 주지 않는다).
#
# 이 자리에 모은 이유는 소비자가 **둘**이기 때문이다: 조사 질의를 역할 접속으로 보내는
# `run-readonly.sh` 와 역할 SQL 을 소유자 접속으로 보내는 `apply-readonly-role.sh`. 둘이 같은 술어를
# 각자 베껴 들면 한쪽만 고쳐지는 날이 오고, 그 날 열리는 것은 「검사한 파일과 보낸 파일이 다르다」다.
#
# 호출자는 **git 을 부르기 전에** `tools/prod-env.sh` 를 source 해야 한다 — 그 조각이 `GIT_*` 를 접두로
# 비운다. `git -C <트리>` 는 `GIT_DIR` 을 이기지 못하므로, 그 변수 하나면 아래 술어가 **다른 저장소**를
# 읽는다. 같은 사유로 git 호출마다 `--no-replace-objects` 를 준다 — `refs/replace/<sha>` 가 있으면
# `cat-file` 이 이력에 없는 객체를 내놓는다(17F 실측). 그 환경변수(`GIT_NO_REPLACE_OBJECTS`)는 위
# 비우기에 함께 쓸려 나가므로 플래그여야 한다.
#
# 호출자는 `_census_speaker` 에 자기 이름을 넣는다(거절 문면의 접두).

# <경로> — `<커밋>:<경로>` 에 rev 문법이 섞이면 다른 객체가 나간다(`HEAD:a:b` · `HEAD~1:…` · `:./…`).
# 절대 경로 · `..` 성분 · `:` · 앞의 `-`·`.` · 개행을 거절한다.
#
# 알려진 제한 하나 — 술어가 `..` 를 **담은** 모든 이름을 막으므로 `a..b.sql` 같은 정상 이름도 거절된다.
# 보수적으로 틀린 쪽이고 `tools/census/` 에 해당이 없어 그대로 둔다.
_census_reject_path() {
  case "$1" in
    /* | -* | .*)
      echo "${_census_speaker}: $1 — 인자는 저장소 루트 상대 경로여야 한다(절대 경로·'-'·'.' 로 시작 불가)" >&2
      return 2 ;;
    *:* | *..*)
      echo "${_census_speaker}: $1 — 경로에 ':' 또는 '..' 가 있다(rev 문법 주입) — 보내지 않았다" >&2
      return 2 ;;
  esac
  if [ "$1" != "${1%$'\n'*}" ]; then
    echo "${_census_speaker}: 경로에 개행이 있다 — 보내지 않았다" >&2
    return 2
  fi
}

# <저장소 루트> — `HEAD` 를 **한 번** 풀어 그 객체 이름을 stdout 에 낸다. 종류·모드·크기·바이트를 네 번
# 따로 `HEAD:` 로 물으면 그 사이에 HEAD 가 움직일 수 있고(공유 worktree 의 동시 커밋), 그것이 이 설계가
# 걷어낸 「두 읽기」와 같은 꼴이다.
_census_head_commit() {
  local head
  if ! head="$(git -C "$1" --no-replace-objects rev-parse --verify HEAD^{commit} 2>/dev/null)"; then
    echo "${_census_speaker}: HEAD 를 풀지 못했다(커밋이 없는 저장소인가) — 보내지 않았다" >&2
    return 2
  fi
  printf '%s\n' "$head"
}

# <루트> <커밋> <경로> <상한 바이트> — 보낼 객체가 **일반 파일 blob** 이고 한 인자에 실리는지 본다.
# 트리·부재·submodule 은 `cat-file -t` 가 가르고, 커밋된 심링크(모드 120000)는 blob 이지만 내용이 대상
# 경로라 `ls-tree` 의 모드로 가른다. 리눅스의 단일 인자 상한은 `MAX_ARG_STRLEN` = 32 × 페이지 =
# 131,072 바이트이고, 넘으면 psql 이 `Argument list too long` 으로 크게 실패하는데 그 말이 원인을 말하지
# 않으므로 **접속 전에** 재서 원인을 말하며 거절한다.
_census_blob_ready() {
  local root="$1" commit="$2" path="$3" cap="$4" kind mode size
  if ! kind="$(git -C "$root" --no-replace-objects cat-file -t "${commit}:${path}" 2>/dev/null)"; then
    echo "${_census_speaker}: ${commit}:${path} 이 없다 — 저장소 루트 상대 경로이고 커밋돼 있어야 한다" >&2
    return 2
  fi
  if [ "$kind" != blob ]; then
    echo "${_census_speaker}: ${commit}:${path} 이 blob 이 아니다(${kind}) — 보내지 않았다" >&2
    return 2
  fi
  mode="$(git -C "$root" --no-replace-objects ls-tree "$commit" -- "$path" | cut -d' ' -f1)"
  case "$mode" in
    100644 | 100755) : ;;
    *)
      echo "${_census_speaker}: ${commit}:${path} 의 모드가 일반 파일이 아니다(${mode:-없음}) — 보내지 않았다" >&2
      return 2 ;;
  esac
  size="$(git -C "$root" --no-replace-objects cat-file -s "${commit}:${path}")"
  if [ "$size" -ge "$cap" ]; then
    echo "${_census_speaker}: ${commit}:${path} 이 ${size} 바이트다 — 한 인자로 보낼 수 있는 상한(${cap}, 커널 한계 131072)을 넘어 보내지 않았다. 쪼개라" >&2
    return 2
  fi
}

# <루트> <커밋> <경로> — 커밋된 바이트를 **그대로** stdout 에 흘린다. 검사와 전송이 같은 객체 이름에서
# 나오므로 그 사이의 worktree 바꿔치우기·index 비트(`assume-unchanged`·`skip-worktree`)·로컬 clean
# 필터가 보내는 바이트를 바꿀 수 없다 — `cat-file blob` 은 그 어느 것도 보지 않는다.
_census_blob_bytes() {
  git -C "$1" --no-replace-objects cat-file blob "${2}:${3}"
}

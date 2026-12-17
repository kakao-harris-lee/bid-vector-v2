# commands — worktree 루트 · 산출물 커밋 `aed74ffef` 에서

| 명령 | exit | 핵심 결과 한 줄 |
|---|---|---|
| `./tools/prod-guards-check.sh`(전경) | 0 | 통과 2009 · 어긋남 0(앞 판 1989 — release 절이 스물을 더했다) |
| `./gradlew --no-daemon check`(빌드 래퍼) → `python3 tools/duplication-ratchet.py` | 0 · 0 | 마지막 HEAD 는 PR 의 CI 가 정본 |
| **리허설** — 고친 `tools/prod-release.sh --apply`(임시 상태 디렉터리 · 시험용 태그 · 실 빌드 · 실 게이트) | 0 | 이미지 넷의 위생 · 취약점 게이트 OK · manifest 생성 — 운영 상태 디렉터리와 `rel-*` · `:local` 태그 무접촉 |
| 같은 태그로 dry-run 한 번 더(상태 디렉터리에 `current` 를 둔 뒤) | 1 | 「manifest 가 이미 있다」 뒤에 안내 넷 줄 — 현행 release 이름 · HEAD 12 자 · 조건 문장 · `git checkout --detach <40 자>` |

- **리허설의 시간**(줄마다 벽시계를 붙여 읽었다): bootJar 18 초 · **캐시 없는 compose 빌드 72 초** · 게이트 여덟 2 분 17 초 · 합 3 분 48 초
  (같은 날 새벽 캐시로 지은 release 는 2 분 30 초였다). 빌드 로그에서 OS 꾸러미 줄이 실제로 돌았다(apk 줄의 `r30 → r34` 상향 ·
  apt 줄 둘). `CACHED` 로 찍힌 것은 베이스 `FROM` · `WORKDIR` 와, web 과 proxy 가 **같은 빌드 안에서** 나눠 쓴 같은 단계뿐이다.
- **변이**(구현 레인 · 버릴 사본): `--no-cache` 를 뺀 판 → 어긋남 3(apply 둘 · dry-run 하나) / 안내 조건을 뒤집은 판 → 어긋남 7.
- **주석만 바꾼 Dockerfile**: 두 파일의 diff 가 주석 줄뿐이다(`git diff ca535f53f.. -- docker/ | command grep '^[+-][^#+-]'` 빈 출력).
- **runbook 줄 등재**: 줄 집합 가드가 초록 — §3 의 옛 줄 하나를 새 줄로 바꾸고 §2 의 새 블록 줄 하나를 더했다.
